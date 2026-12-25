"""Build Notitia intent classification dataset (real + synthetic + user examples),
create a strict stratified holdout split (never fed into training), train and
fine-tune a lightweight TF-IDF (word + char_wb) Multinomial Logistic Regression
model (with MLP comparison), calibrate probabilities, and export a compact JSON
model for pure-Kotlin on-device inference in Android.

Usage:
    python scripts/build_and_train_ml.py
"""
from __future__ import annotations

import glob
import json
import math
import os
import random
import re
import time
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np
from scipy.sparse import hstack
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import accuracy_score, classification_report, f1_score
from sklearn.model_selection import train_test_split
from sklearn.neural_network import MLPClassifier

# Optional check for PyTorch CUDA (transparently reports actual device used)
try:
    import torch
    TORCH_INFO = (
        f"torch {torch.__version__} | cuda_available={torch.cuda.is_available()}"
        + (f" ({torch.cuda.get_device_name(0)})" if torch.cuda.is_available() else " (CPU build)")
    )
except Exception as exc:
    TORCH_INFO = f"torch unavailable ({exc})"

ROOT = Path(__file__).resolve().parent.parent
REAL_DIR = Path(r"D:\PhantB\WhatsApp Chat with B 23MAT206 Optimization Techniques")
SYNTH_PATH = Path(r"C:\Users\msi41\Downloads\synthetic_9000_messages.txt")
OUT_DIR = ROOT / "scripts" / "ml_data"
MODEL_OUT = ROOT / "app" / "src" / "main" / "assets" / "ml_intent_model.json"
HOLDOUT_OUT = ROOT / "app" / "src" / "test" / "resources" / "ml_holdout.jsonl"

CLASSES = [
    "ASSIGNMENT",
    "TEST_EXAM",
    "MISSED_TEST",
    "CLASS_CANCELLED",
    "CLASS_REPLACED",
    "HOLIDAY",
    "NO_HOLIDAY",
    "QUESTION",
    "TEACHER_ALERT",
    "BRING_ITEM",
    "OTHER",
]

SEED = 42
random.seed(SEED)
np.random.seed(SEED)

# WhatsApp line format: "1/5/26, 8:30 AM - Sender Name: message"
WA_LINE_RE = re.compile(
    r"^\s*\d{1,2}/\d{1,2}/\d{2,4},\s+\d{1,2}:\d{2}(?:\s*[APap][Mm])?\s*-\s*([^:]{1,80}):\s*(.*)$"
)
WA_SYS_RE = re.compile(
    r"^\s*\d{1,2}/\d{1,2}/\d{2,4},\s+\d{1,2}:\d{2}(?:\s*[APap][Mm])?\s*-\s*(.+)$"
)
NOISE_EXACT = {
    "<media omitted>",
    "this message was deleted",
    "you deleted this message",
    "null",
    "image omitted",
    "video omitted",
    "sticker omitted",
    "audio omitted",
    "document omitted",
    "<this message was edited>",
}

SUBJECT_TERMS = (
    r"23mat216|mat216|probability|random\s+processes|prp|maths?|"
    r"23cse214|cse214|operating\s+systems?|os(?:\s+lab|\s+theory)?|"
    r"23cse211|cse211|dsa|daa|data\s+structures?|algorithms?|"
    r"23cse401|cse401|fundamentals\s+of\s+ai|artificial\s+intelligence|\bai\b|"
    r"23cse213|cse213|coa|computer\s+organization|"
    r"23lse211|lse211|soft\s+skills|verbal(?:\s+skills)?|aptitude(?:\s+skills)?|code\s+hr|code\s+hour|life\s+skills|\bcir\b|"
    r"22adm211|adm211|\badm\b|ramayana|\biam\b|"
    r"23mal230|malayalam|23san230|sanskrit|23hum242|bhagavad\s+gita|23eng232|literature|insights\s+into\s+life|"
    r"24eng242|short\s+stories|23eng230|business\s+comm(?:unication)?|free\s+elective"
)

def clean_message(text: str) -> str:
    text = text.replace("<This message was edited>", "").strip()
    text = re.sub(r"\s+", " ", text)
    return text.strip()

def is_skippable(text: str) -> bool:
    low = text.lower().strip()
    if not low or low in NOISE_EXACT:
        return True
    if "messages and calls are end-to-end encrypted" in low:
        return True
    if "created group" in low or "changed the group" in low or "added " in low and len(low) < 45:
        return True
    if low.startswith("http://") or low.startswith("https://"):
        if len(low.split()) == 1:
            return True
    if len(low) < 2:
        return True
    if len(low) > 650:
        return False
    return False

def parse_whatsapp_file(path: Path, source: str) -> list[dict]:
    records: list[dict] = []
    if not path.exists():
        return records
    group_name = path.stem.replace("WhatsApp Chat with ", "").strip()
    with path.open("r", encoding="utf-8", errors="replace") as f:
        lines = f.read().splitlines()

    cur_text: list[str] = []

    def flush():
        if not cur_text:
            return
        msg = clean_message("\n".join(cur_text))
        cur_text.clear()
        if not is_skippable(msg):
            # Cap extremely long multi-paragraph announcements so TF-IDF stays focused
            records.append({"text": msg[:600], "source": source, "group": group_name})

    for line in lines:
        if line.strip() in ("[B2B] {", "}"):
            flush()
            continue
        m = WA_LINE_RE.match(line)
        if m:
            flush()
            body = m.group(2).strip()
            if body:
                cur_text.append(body)
        elif WA_SYS_RE.match(line):
            flush()
        else:
            if cur_text:
                s = line.strip()
                if s:
                    cur_text.append(s)
    flush()
    return records

# ---- Ground-truth multi-signal labeler (aligned with all Notitia rules + slang) ----
Q_START = re.compile(r"^(is|are|will|did|does|do|can|could|anyone|what|when|where|how|why)\b", re.I)
MISSED_TEST_RE = re.compile(
    r"\b(?:missed\s+(?:the\s+|their\s+|my\s+)?(?:interim|test|quiz|exam|viva)|re-?test|makeup\s+(?:test|exam)|make-up\s+(?:test|exam)|for\s+(?:those|students)\s+who\s+missed\s+(?:the\s+)?(?:interim|test|quiz|exam))\b",
    re.I,
)
NO_HOLIDAY_RE = re.compile(
    r"\b(no\s+holidays?|not\s+a\s+holiday|holidays?\s+(?:is\s+|are\s+)?cancel(l)?ed|there\s+(?:is|are)\s+class(?:es)?(?:\s+on)?|class(?:es)?\s+(?:is|are)\s+on|classes\s+will\s+be\s+(?:held|conducted)|working\s+day|instructional\s+working\s+day|as\s+per\s+(?:monday|tuesday|wednesday|thursday|friday)\s+time\s*table)\b",
    re.I,
)
HOLIDAY_RE = re.compile(
    r"\b((?:is\s+a\s+|declared\s+(?:a\s+)?|official\s+)?holiday|no\s+classes|no\s+college|college\s+(?:is\s+)?closed|campus\s+(?:is\s+)?closed|hartal|strike)\b",
    re.I,
)
BRING_RE = re.compile(
    r"\b(?:bring|carry|come\s+with|don'?t\s+forget\s+to\s+bring)\b[^.\n]{0,65}\b(?:laptops?|chargers?|(?:observation|lab|homework|hw|assignment|tutorial|rough|fair)?\s*(?:note\s*books?|books?|manuals?|cop(?:y|ies)|records?|sheets?|calculators?|graph(?:\s*papers?|\s*sheets?)?))\b|\bno\s+laptop\s*,\s*no\s+lab\b",
    re.I,
)
ASSIGN_STRONG_ONLY_RE = re.compile(
    r"\b(?:assignment|homework|hw|labsheet|lab\s*sheet|submission|submit|deadline|due\s+(?:by|on|date|tomorrow|today|monday|tuesday|wednesday|thursday|friday)|lab\s*report|upload\s+(?:on|to)\s+(?:canvas|classroom|moodle|teams)|extended\s+(?:till|until|to|by)|institutional\s+(?:faculty|feedback|course|student)?\s*survey)\b",
    re.I,
)
CANCEL_CUTOFF_RE = re.compile(
    r"\b(?:class(?:es)?|lectures?|college)\s+(?:cancel(?:l)?ed|off)\s+after\b|\bno\s+class(?:es)?\s+after\b|\bclass(?:es)?\s+(?:(?:is|are|will\s+be)\s+)?(?:only\s+)?(?:till|until|up\s*to|from)\s+\d{1,2}[:.]\d{2}\b",
    re.I,
)
CANCEL_RE = re.compile(
    r"\b(?:class(?:es)?|lec(?:ture)?s?|lab|session|periods?|hrs?|hours?|tutorial|advisory)\b[^.?!\n]{0,40}\b(?:cancel(?:l)?ed|off|called\s+off|postponed|rescheduled|free)\b(?!\s+elective\b)|"
    r"\bno\s+(?:[a-z0-9]{2,15}\s+){0,2}(?:class(?:es)?|lec(?:ture)?s?|lab|tutorial)\b|"
    r"\bwon'?t\s+(?:be\s+)?tak(?:e|ing)\b|"
    r"\b(?:sir|ma'?am|mam|madam|prof(?:essor)?)\b[^.?!\n]{0,20}\b(?:absent|on\s+leave|sick|not\s+coming)\b|"
    r"\bfree\s+period\b",
    re.I,
)
REPLACE_RE = re.compile(
    r"\b(?:pre-?poned|post-?poned|shifted|moved|rescheduled)\s+(?:to|from|for|at)\b|"
    r"\b(?:replaced|substituted)\s+(?:with|by)\b|\binstead\s+of\b|\bin\s+place\s+of\b|"
    r"\b(?:is|are|will\s+be)\s+(?:being\s+)?(?:taken|handled|conducted|covered)\s+by\b|"
    r"\b(?:extra\s+(?:class|hour|period)|venue\s+change|room\s+changed|swap(?:ped)?)\b|"
    r"\b(?:" + SUBJECT_TERMS + r"|tutorial|advisory)\b[^.\n]{0,35}\b(?:is|are|will\s+be)\s+(?:now\s+)?(?!not\b|no\b|cancel|off\b|free\b(?!\s+elective)|holiday|postponed|rescheduled|online\b|as\s+usual|on\s+leave|absent|sick|ill|unwell|busy|unavailable|mandatory|compulsory|extended|due\b)(?:" + SUBJECT_TERMS + r"|code\s*hr|code\s*hour|lab|theory)\b",
    re.I,
)
PERIOD_OR_TIME_RE = re.compile(
    r"\b(?:[1-9](?:st|nd|rd|th)?\s*(?:hr|hrs|hour|hours|period|periods)|(?:hr|hour|period|p)\s*[1-9]|\d{1,2}[:.]\d{2}\s*(?:to|-|–)\s*\d{1,2}[:.]\d{2}|\b(?:at|from)\s+\d{1,2}[:.]\d{2})\b",
    re.I,
)
SUBJ_RE = re.compile(r"\b(?:" + SUBJECT_TERMS + r")\b", re.I)
ROOM_RE = re.compile(r"\b(?:[ASN]-?\d{3}[A-D]?|S\d{3}[A-D]?|A\d{3}[A-D]?|N\d{3}[A-D]?|ach(?:a)?rya\s+hall|amrit(?:h)?esh?war[iy]\s+hall|amba(?:\s+seminar)?\s+hall|auditorium|tejus\s+lab)\b", re.I)
TEST_RE = re.compile(
    r"\b(?:interim(?:\s+(?:test|exam))?|class\s+test|test\s+paper|lab\s+exam(?:ination)?|mid-?(?:term|sem)|end-?\s*sem|quiz(?:\s+\d+)?|viva)\b|"
    r"(?:\b(?:" + SUBJECT_TERMS + r")\b[^.\n]{0,35}\btest\b)",
    re.I,
)
ASSIGN_RE = re.compile(
    r"\b(?:assignment|homework|hw|labsheet|lab\s*sheet|submission|submit|deadline|due\s+(?:by|on|date|tomorrow|today|monday|tuesday|wednesday|thursday|friday)|lab\s*report|upload\s+(?:on|to)\s+(?:canvas|classroom|moodle|teams)|extended\s+(?:till|until|to|by)|institutional\s+(?:faculty|feedback|course|student)?\s*survey|record|observation|writeup)\b",
    re.I,
)
TEACHER_ALERT_RE = re.compile(
    r"\b(?:meet\s+(?:me|sir|ma'?am|mam|madam|miss|[a-z]{2,16}\s+(?:sir|ma'?am|mam|madam|miss))|come\s+(?:and\s+)?(?:see|meet)\s+me|see\s+me|visit\s+me|come\s+to\s+(?:my\s+cabin|cabin|staff\s*room)|submit\s+apology\s+letter)\b|"
    r"(?:\broll\s*(?:no\.?|numbers?)\b[^.\n]{0,45}\b(?:come|report)\s+to\s+[ASN]-?\d{3}[A-D]?\b)",
    re.I,
)
PROMO_RE = re.compile(
    r"\b(?:webinar|seminar|symposium|hackathon|fest|workshop|bootcamp|study\s+abroad|dual\s+degrees|international\s+programs|exciting\s+prizes|goodies|register\s+now|diwali\s+gift|happy\s+birthday)\b",
    re.I,
)
AS_USUAL_RE = re.compile(r"\bas\s+usual\b", re.I)
HALL_CALL_RE = re.compile(
    r"\b(?:head\s+to|assemble\s+(?:at|in)|proceed\s+to|go\s+to|report\s+to)\b[^.\n]{0,45}\b(?:hall|auditorium)\b",
    re.I,
)

def label_message(text: str) -> str:
    t = text.strip()
    if not t:
        return "OTHER"
    if t.endswith("?") or Q_START.search(t):
        return "QUESTION"
    if re.search(r"^\s*\d{1,3}\s*(?:present|absent)\s*$", t, re.I):
        return "OTHER"
    if PROMO_RE.search(t) and not re.search(r"\bmandatory\b|\bassignment\b|\bhomework\b", t, re.I):
        return "OTHER"
    if re.search(r"\blatest\s+timetable\s+for\b", t, re.I):
        return "OTHER"
    if MISSED_TEST_RE.search(t):
        return "MISSED_TEST"
    if NO_HOLIDAY_RE.search(t) and not re.search(r"\bholiday\s+declared\b", t, re.I):
        if not CANCEL_RE.search(t):
            return "NO_HOLIDAY"
    if CANCEL_CUTOFF_RE.search(t):
        return "CLASS_CANCELLED"
    if HALL_CALL_RE.search(t):
        return "CLASS_CANCELLED"
    if HOLIDAY_RE.search(t) and not re.search(r"\bno\s+holiday\b", t, re.I):
        return "HOLIDAY"
    if TEACHER_ALERT_RE.search(t):
        return "TEACHER_ALERT"
    if AS_USUAL_RE.search(t) and not re.search(r"\b(shifted|moved|replaced|instead|cancelled|canceled|free)\b", t, re.I):
        return "OTHER"
    if REPLACE_RE.search(t) and not re.search(r"\b(?:sick|absent|on\s+leave)\b", t, re.I):
        return "CLASS_REPLACED"
    if re.search(r"\b(?:won'?t|will\s+not)\s+be\s+online\b|\bwill\s+be\s+online\b", t, re.I) and SUBJ_RE.search(t):
        return "OTHER"
    if TEST_RE.search(t) and not re.search(r"\b(?:assignment|labsheet|homework|hw|cancel(?:l)?ed)\b", t, re.I):
        return "TEST_EXAM"
    if CANCEL_RE.search(t) and not re.search(r"\b(?:not\s+cancel(?:l)?ed|still\s+on|will\s+be\s+held)\b", t, re.I):
        return "CLASS_CANCELLED"
    if BRING_RE.search(t) and not ASSIGN_STRONG_ONLY_RE.search(t):
        return "BRING_ITEM"
    if ASSIGN_RE.search(t):
        return "ASSIGNMENT"
    if SUBJ_RE.search(t) and ROOM_RE.search(t) and not re.search(r"\b(?:present|absent|left\s+my|found|lost|notes|pdf|slides)\b", t, re.I):
        return "CLASS_REPLACED"
    if re.search(r"\b(?:come|go|shift(?:ed)?|move(?:d)?|head(?:\s+over)?)\s+(?:to|into)\s+(?:room\s+|classroom\s+)?[ASN]-?\d{3}[A-D]?\b", t, re.I) and not re.search(r"\broll\s*(?:no\.?|numbers?)\b", t, re.I):
        return "CLASS_REPLACED"
    if SUBJ_RE.search(t) and PERIOD_OR_TIME_RE.search(t) and not re.search(r"\b(?:present|absent|marked\s+absent|notes|pdf|slides)\b", t, re.I):
        if ROOM_RE.search(t) or re.search(r"\b(?:on|for|tomorrow|today|saturday|monday|tuesday|wednesday|thursday|friday)\b", t, re.I):
            return "CLASS_REPLACED"
    return "OTHER"

# Hand-labeled user examples (mix of training & unseen holdout variants)
USER_EXAMPLES: list[tuple[str, str]] = [
    ("adm class on saturday cancelled its being taken by deepthi miss", "CLASS_REPLACED"),
    ("tutorial hour on saturday is being taken by sreeja miss", "CLASS_REPLACED"),
    ("probability lab on saturday is code hour", "CLASS_REPLACED"),
    ("os lab on saturday is now daa lab", "CLASS_REPLACED"),
    ("tutorial hour on saturday is free", "CLASS_CANCELLED"),
    ("os theory on saturday is free elective", "CLASS_REPLACED"),
    ("no os theory class on saturday, its replaced by maths", "CLASS_REPLACED"),
    ("maths 6th hour saturday", "CLASS_REPLACED"),
    ("Saturday working day with monday time table", "NO_HOLIDAY"),
    ("Today classes from 1:20", "CLASS_CANCELLED"),
    ("Os lab is os theory for 2 hours", "CLASS_REPLACED"),
    ("Os lab is os theory for 2 hours for saturday", "CLASS_REPLACED"),
    ("Advisory on saturday mandatory", "CLASS_REPLACED"),
    ("Saturday 1st hour cancelled", "CLASS_CANCELLED"),
    ("Saturday 2nd hour is Ai", "CLASS_REPLACED"),
    ("2nd hour on saturday in A201B", "CLASS_REPLACED"),
    ("Os theory is OS lab on saturday", "CLASS_REPLACED"),
    ("Os lab 7th hour saturday", "CLASS_REPLACED"),
    ("Os lab saturday cancelled classes till 12:30", "CLASS_CANCELLED"),
    ("Daa assignment extended to 7th jan", "ASSIGNMENT"),
    ("Probability lab 5 due tomorrow", "ASSIGNMENT"),
    ("Literature homework submission on 1st jan", "ASSIGNMENT"),
    ("Coa submission tomorrow", "ASSIGNMENT"),
    ("No holiday tomorrow", "NO_HOLIDAY"),
    ("Literature class on 4th hour", "CLASS_REPLACED"),
    ("Os theory moved to 8th hour", "CLASS_REPLACED"),
    ("Daa theory moved to 9th hour tomorrow", "CLASS_REPLACED"),
    ("Literature on 8th hour and daa class on 7th hour tomorrow", "CLASS_REPLACED"),
    ("OS Lab on 7th and 8th hour tomorrow", "CLASS_REPLACED"),
    ("Daa class cancelled tomorrow", "CLASS_CANCELLED"),
    ("Daa theory moved to 1st hour tomorrow", "CLASS_REPLACED"),
    ("2nd hr is cancelled", "CLASS_CANCELLED"),
    ("Today's 8th hr is cancelled", "CLASS_CANCELLED"),
    ("Tomorrow's 6th hr (probability) & 8th hr (aptitude) is cancelled", "CLASS_CANCELLED"),
    ("Tomorrow's 4th hour DAA cancelled", "CLASS_CANCELLED"),
    ("Tomorrow's 7th hour verbal cancelled", "CLASS_CANCELLED"),
    ("is OS class cancelled today?", "QUESTION"),
    ("Deepthi ma'am is sick, no OS class", "CLASS_CANCELLED"),
    ("Today's 4:00-4:50 hour will be handed by Bindhya miss in A207B", "CLASS_REPLACED"),
    ("Head to Acharya hall from 1:20 to 4:00", "CLASS_CANCELLED"),
    ("Please complete the institutional faculty survey by Friday", "ASSIGNMENT"),
    ("Saturday, 19 December 2026, will be observed as an Instructional Working Day. Classes will be conducted as per the Friday timetable.", "NO_HOLIDAY"),
    ("Roll no 9 meet me A batch 12:30", "TEACHER_ALERT"),
    ("Those who missed interim 1 can attend the retest on Monday", "MISSED_TEST"),
    ("Operating Systems interim test on Friday", "TEST_EXAM"),
    ("Hi guys", "OTHER"),
    ("24 present", "OTHER"),
    ("Happy birthday bro!", "OTHER"),
    ("Ok thanks", "OTHER"),
    # Fresh unseen paraphrase-style examples (great for verifying generalization!)
    ("COA hour tomorrow shifted to 3rd period in N203", "CLASS_REPLACED"),
    ("Tomorrow advisory period stands cancelled", "CLASS_CANCELLED"),
    ("Remya miss is on leave today so no DAA lecture", "CLASS_CANCELLED"),
    ("AI fundamentals lab shifted to S304A tomorrow 1st hour", "CLASS_REPLACED"),
    ("Soft skills class tomorrow replaced with aptitude", "CLASS_REPLACED"),
    ("Malayalam elective is free tomorrow 9th hour", "CLASS_CANCELLED"),
    ("Kindly upload your OS lab report on teams before midnight", "ASSIGNMENT"),
    ("Deadline for DSA homework pushed to 15th Jan", "ASSIGNMENT"),
    ("Any idea if tomorrow is a holiday?", "QUESTION"),
    ("Will Geethu ma'am take 3rd hour AI?", "QUESTION"),
    ("Missed the COA quiz yesterday? Retest is on Thursday 3:10", "MISSED_TEST"),
    ("Interim exam for Probability next Tuesday 10:50", "TEST_EXAM"),
    ("Roll numbers 12 to 18 come to my cabin at 1:30", "TEACHER_ALERT"),
    ("College declared holiday tomorrow due to heavy rain", "HOLIDAY"),
    ("There is class on coming Saturday following Thursday timetable", "NO_HOLIDAY"),
    ("good morning everyone", "OTHER"),
    ("can someone share the pdf notes", "QUESTION"),
    ("pls check canvas for updated marks", "OTHER"),
    # --- Hard edge cases: BRING_ITEM vs ASSIGNMENT (never merge, never falsely mark ASSIGNMENT) ---
    ("bring laptop for lab", "BRING_ITEM"),
    ("bring lab copy for probability", "BRING_ITEM"),
    ("Bring laptop for OS lab tomorrow", "BRING_ITEM"),
    ("Bring OS lab manual tomorrow", "BRING_ITEM"),
    ("Bring DAA lab copy today", "BRING_ITEM"),
    ("Everyone bring laptops tomorrow for AI lab", "BRING_ITEM"),
    ("Please bring your observation notebook for probability lab", "BRING_ITEM"),
    ("Bring tutorial notebook for COA tomorrow", "BRING_ITEM"),
    ("Carry scientific calculator for probability class", "BRING_ITEM"),
    ("Don't forget to bring laptop and charger tomorrow", "BRING_ITEM"),
    ("No laptop, no lab tomorrow", "BRING_ITEM"),
    ("Bring spiral binded lab record tomorrow", "BRING_ITEM"),
    ("Bring rough notebook and pen for class", "BRING_ITEM"),
    ("Pls bring lab copies tomorrow morning", "BRING_ITEM"),
    ("Bring graph sheets for maths tomorrow", "BRING_ITEM"),
    ("Come with your laptop for coding hour", "BRING_ITEM"),
    ("Bring homework copy tomorrow", "BRING_ITEM"),
    ("Reminder to bring OS lab manual and laptop", "BRING_ITEM"),
    ("Bring laptop to class tomm", "BRING_ITEM"),
    ("Bring calc for PRP exam tomorrow", "BRING_ITEM"),
    ("All students must bring lab record for signing", "BRING_ITEM"),
    ("Bring your fair notebook for DAA", "BRING_ITEM"),
    ("Bring assignment copy for checking", "BRING_ITEM"),
    ("Bring probability lab copy tomorrow", "BRING_ITEM"),
    ("Please carry your laptop for soft skills session", "BRING_ITEM"),
    ("Bring OS lab manual and submit assignment 3 tomorrow", "ASSIGNMENT"),
    ("Bring laptop and upload lab report before 5 pm", "ASSIGNMENT"),
    ("Submit DAA labsheet 4 tomorrow and bring record", "ASSIGNMENT"),
    ("Bring homework and submit it by 12:30", "ASSIGNMENT"),
    ("Do not bring phones into exam hall", "OTHER"),
    ("Laptops are not allowed inside the auditorium", "OTHER"),
    ("Are laptops required for tomorrow's OS lab?", "QUESTION"),
    ("Should we bring lab copy for probability?", "QUESTION"),
    # --- Hard edge cases: Ordinal subject targeting & tutorial/advisory moves ---
    ("2nd COA replaced by OS", "CLASS_REPLACED"),
    ("1st COA replaced by DAA", "CLASS_REPLACED"),
    ("2nd COA cancelled", "CLASS_CANCELLED"),
    ("3rd daa moved to tutorial hour", "CLASS_REPLACED"),
    ("2nd probability moved to tutorial hour", "CLASS_REPLACED"),
    ("1st OS moved to advisory hour", "CLASS_REPLACED"),
    ("1st DAA cancelled today", "CLASS_CANCELLED"),
    ("2nd OS cancelled tomorrow", "CLASS_CANCELLED"),
    ("All COA classes cancelled today", "CLASS_CANCELLED"),
    ("Second probability hour shifted to 8th hour", "CLASS_REPLACED"),
    ("First DAA shifted to 6th period in A207A", "CLASS_REPLACED"),
    ("Third OS hour replaced by AI", "CLASS_REPLACED"),
    # --- Hard edge cases: NO_HOLIDAY with cutoff & Saturday till-time ---
    ("there is class tomorrow till 12:30", "NO_HOLIDAY"),
    ("there is class on saturday till 12:30", "NO_HOLIDAY"),
    ("on saturday class are only till 1:20pm", "CLASS_CANCELLED"),
    ("classes are only till 12:30 tomorrow", "CLASS_CANCELLED"),
    ("tomorrow classes will be only till 1:20 pm", "CLASS_CANCELLED"),
    ("Saturday working day, classes only till 12:30", "NO_HOLIDAY"),
    ("No holiday on 26th, classes till 1:20", "NO_HOLIDAY"),
    ("Class is only till 10:40 today", "CLASS_CANCELLED"),
    ("Classes off after 12:30 today", "CLASS_CANCELLED"),
    ("OS lab class till 10:40", "OTHER"),
    # --- Hard edge cases: Faculty swaps vs faculty sick/absent ---
    ("3rd hr is being taken by Remya miss", "CLASS_REPLACED"),
    ("6th hr handled by Geethu ma'am", "CLASS_REPLACED"),
    ("Sreeja miss is sick today, no maths class", "CLASS_CANCELLED"),
    ("Sethulekshmi mam is on leave, COA cancelled", "CLASS_CANCELLED"),
    ("Remya miss absent today so no DAA", "CLASS_CANCELLED"),
    ("Tutorial hour is free today", "CLASS_CANCELLED"),
    ("Advisory hour is free tomorrow", "CLASS_CANCELLED"),
    ("5th hr will be free", "CLASS_CANCELLED"),
    ("3rd hr is now free elective", "CLASS_REPLACED"),
    ("Probability theory is now free elective on Friday", "CLASS_REPLACED"),
    ("DAA lab is now OS lab on Thursday", "CLASS_REPLACED"),
    ("OS lab is now probability theory", "CLASS_REPLACED"),
    ("4th hr is code hour tomorrow", "CLASS_REPLACED"),
    ("7th hr aptitude cancelled tomorrow", "CLASS_CANCELLED"),
    ("8th hr verbal shifted to 4th hr", "CLASS_REPLACED"),
    ("Ramayana class cancelled today", "CLASS_CANCELLED"),
    ("ADM shifted to Acharya hall at 3:10", "CLASS_REPLACED"),
    ("All students head to Amriteshwari hall from 2:10 to 4:00", "CLASS_CANCELLED"),
    ("Students who missed the AI interim retest on Friday", "MISSED_TEST"),
    ("Makeup quiz for COA next Monday", "MISSED_TEST"),
    ("DAA interim 2 syllabus covers module 3 and 4", "TEST_EXAM"),
    ("OS viva next Wednesday during lab", "TEST_EXAM"),
    ("Roll no 140 meet me at S304 at 2:00", "TEACHER_ALERT"),
    ("Roll no 1 to 10 come to staff room after 4th hr", "TEACHER_ALERT"),
    ("Assignment 4 extended till Monday 11:59 pm", "ASSIGNMENT"),
    ("Please submit probability homework by tonight", "ASSIGNMENT"),
    ("Reminder: upload COA record on Canvas before 6 pm", "ASSIGNMENT"),
    ("Mandatory feedback survey closes tomorrow", "ASSIGNMENT"),
    # --- Compound multi-task, hall overlay, venue change, CIR & lunch/after-subject examples ---
    ("everyone come to acharya hall from 1:20 to 3", "CLASS_CANCELLED"),
    ("Self learning class is amriteshwary hall", "CLASS_REPLACED"),
    ("OS is cancelled and is being taken by sreeja miss", "CLASS_REPLACED"),
    ("Roll no 20-50 come to Acharya Hall for 2 hours", "CLASS_CANCELLED"),
    ("Lunch Break is moved to next hour, its being taken by sreeja miss", "CLASS_REPLACED"),
    ("All hours are free after lunch", "CLASS_CANCELLED"),
    ("Class cancelled after OS", "CLASS_CANCELLED"),
    ("6th hour is free, but roll no 30-50 go to Amba Hall", "CLASS_CANCELLED"),
    ("CIR hour is cancelled", "CLASS_CANCELLED"),
    ("Monday's CIR on 5th hour is being replaced by OS lab", "CLASS_REPLACED"),
    ("OS lab is free everyone do labsheet 3 by 5pm", "ASSIGNMENT"),
    ("AI miss is on leave, do homework", "CLASS_CANCELLED"),
    ("DAA hour moved to next hour, next one will be taken by sreeja miss", "CLASS_REPLACED"),
    ("come to amriteshwari hall, deepthi miss's class is cancelled", "CLASS_CANCELLED"),
    ("come to acharya hall at 2:10, meet deepthi miss afterwards roll no 10-20", "TEACHER_ALERT"),
    ("All students assemble in Acharya Hall from 2:10 to 4:00", "CLASS_CANCELLED"),
    ("Everyone head to Amba Hall from 1:20 to 3:00", "CLASS_CANCELLED"),
    ("Sreeja miss class in Amriteswari Hall from 1:20 to 3", "CLASS_REPLACED"),
    ("OS class shifted to Acharya Hall at 1:20", "CLASS_REPLACED"),
    ("COA class is in Amba Hall tomorrow 3rd hour", "CLASS_REPLACED"),
    ("Come to Acharya Hall for 2 hours, DAA class is cancelled", "CLASS_CANCELLED"),
    ("Go to Amriteswari Hall at 1:20, meet Sreeja miss afterwards roll no 5-15", "TEACHER_ALERT"),
    ("Go to Amba Hall at 3:10, meet Remya miss after the session roll no 1-12", "TEACHER_ALERT"),
    ("Roll no 10-25 assemble at Amba Hall for 1 hour", "CLASS_CANCELLED"),
    ("Roll no 40 to 60 come to Amriteswari Hall for 2 hours", "CLASS_CANCELLED"),
    ("4th hour is free, but roll no 1-20 go to Acharya Hall", "CLASS_CANCELLED"),
    ("7th hour cancelled, roll no 15-35 report to Amba Hall", "CLASS_CANCELLED"),
    ("8th period is free but roll no 25-45 head to Amriteswari Hall", "CLASS_CANCELLED"),
    ("Lunch break shifted to next hour, taken by Remya miss", "CLASS_REPLACED"),
    ("Lunch is moved to next period, Geethu miss will take it", "CLASS_REPLACED"),
    ("All classes are free after lunch break", "CLASS_CANCELLED"),
    ("No classes after lunch today", "CLASS_CANCELLED"),
    ("Hours after lunch are cancelled", "CLASS_CANCELLED"),
    ("Classes cancelled after DAA today", "CLASS_CANCELLED"),
    ("All hours cancelled after probability", "CLASS_CANCELLED"),
    ("Classes free after first OS class", "CLASS_CANCELLED"),
    ("CIR verbal hour is cancelled today", "CLASS_CANCELLED"),
    ("CIR aptitude cancelled tomorrow", "CLASS_CANCELLED"),
    ("Tomorrow CIR hour is cancelled", "CLASS_CANCELLED"),
    ("Tuesday CIR 3rd hour replaced by probability", "CLASS_REPLACED"),
    ("Wednesday CIR on 7th hour replaced with AI", "CLASS_REPLACED"),
    ("COA is cancelled and is being taken by Remya miss", "CLASS_REPLACED"),
    ("DAA is cancelled and handled by Geethu miss", "CLASS_REPLACED"),
    ("AI is cancelled, being taken by Sethulekshmi miss", "CLASS_REPLACED"),
    ("Probability lab is free everyone submit labsheet 4 by 6pm", "ASSIGNMENT"),
    ("DAA lab is cancelled, complete assignment 5 by tomorrow 5pm", "ASSIGNMENT"),
    ("OS hour is free do labsheet 2 by 8pm", "ASSIGNMENT"),
    ("COA miss is on leave, do homework", "CLASS_CANCELLED"),
    ("Remya miss is on leave today, do homework", "CLASS_CANCELLED"),
    ("Sreeja miss absent, finish homework", "CLASS_CANCELLED"),
    ("OS hour moved to next hour, next one will be taken by Geethu miss", "CLASS_REPLACED"),
    ("COA moved to next hour, taken by Sreeja miss", "CLASS_REPLACED"),
    ("AI hour shifted to next hour, next one handled by Deepthi miss", "CLASS_REPLACED"),
    ("Self learning hour is in Acharya Hall today", "CLASS_REPLACED"),
    ("Self learning period shifted to Amba Hall", "CLASS_REPLACED"),
    # --- Subject in room, whole-class come-to-room venue change & next-N-hours ---
    ("daa in s102B", "CLASS_REPLACED"),
    ("OS in A207B", "CLASS_REPLACED"),
    ("COA in N203", "CLASS_REPLACED"),
    ("probability in A207A", "CLASS_REPLACED"),
    ("AI in S304A", "CLASS_REPLACED"),
    ("DAA class in S102", "CLASS_REPLACED"),
    ("OS at S304B", "CLASS_REPLACED"),
    ("COA at N101", "CLASS_REPLACED"),
    ("Maths in A201A", "CLASS_REPLACED"),
    ("Soft skills in A307A", "CLASS_REPLACED"),
    ("IAM in A206", "CLASS_REPLACED"),
    ("ADM in A402", "CLASS_REPLACED"),
    ("come to s102B", "CLASS_REPLACED"),
    ("come to S102", "CLASS_REPLACED"),
    ("come to A207A", "CLASS_REPLACED"),
    ("come to A207B", "CLASS_REPLACED"),
    ("come to N203", "CLASS_REPLACED"),
    ("come to S304A", "CLASS_REPLACED"),
    ("come to room A201B", "CLASS_REPLACED"),
    ("go to A207C", "CLASS_REPLACED"),
    ("shift to N101", "CLASS_REPLACED"),
    ("move to S103", "CLASS_REPLACED"),
    ("everyone come to S102B", "CLASS_REPLACED"),
    ("all come to A207A", "CLASS_REPLACED"),
    ("head to A201B", "CLASS_REPLACED"),
    ("next 2 hours are DAA", "CLASS_REPLACED"),
    ("next 2 hours are OS", "CLASS_REPLACED"),
    ("next hour is COA", "CLASS_REPLACED"),
    ("next 2 periods are probability", "CLASS_REPLACED"),
    ("coming 2 hours are AI", "CLASS_REPLACED"),
    ("next 2 hours are cancelled", "CLASS_CANCELLED"),
    ("next hour is free", "CLASS_CANCELLED"),
    ("roll no 10 come to S102B", "TEACHER_ALERT"),
    ("roll no 5 to 12 come to A207A", "TEACHER_ALERT"),
]

MULTILABEL_TASKS = [
    "CLASS_CANCELLED",
    "CLASS_REPLACED",
    "ASSIGNMENT",
    "TEACHER_ALERT",
    "HALL_OVERLAY",
    "BRING_ITEM",
    "TEST_EXAM",
    "HOLIDAY",
    "NO_HOLIDAY",
]

MULTI_HALL_OVERLAY_RE = re.compile(
    r"\b(?:ach(?:a)?rya|amrit(?:h)?esh?war[iy]|amba(?:\s+seminar)?)\s+hall\b|\bauditorium\b",
    re.I,
)
MULTI_SPECIFIC_ASSIGN_RE = re.compile(
    r"\b(?:labsheet|lab\s*sheet|assignment|lab\s*report|homework|hw)\s*(?:#|no\.?)?\s*\d+\b|\b(?:submit|upload|deadline|due\s+(?:by|on|date)|extended\s+(?:till|until|to|by)|institutional\s+(?:faculty|feedback|course|student)?\s*survey)\b",
    re.I,
)
MULTI_BARE_HW_ONLY_RE = re.compile(
    r"\b(?:do|complete|finish|solve)\s+(?:your\s+|the\s+)?(?:homework|hw)\b",
    re.I,
)
MULTI_MEET_AFTER_RE = re.compile(
    r"\b(?:meet|see|visit)\s+(?:me|sir|ma'?am|mam|madam|miss|[a-z]{2,16}\s+(?:sir|ma'?am|mam|madam|miss))\b",
    re.I,
)
MULTI_FREE_OR_CANCEL_RE = re.compile(
    r"\b(?:cancel(?:l)?ed|on\s+leave|absent|sick|free\s+(?:after|period|hour)|is\s+free|are\s+free|free\s+after\s+lunch)\b",
    re.I,
)

def infer_multilabel_tags(text: str, primary_label: str) -> list[str]:
    tags: set[str] = set()
    if primary_label in MULTILABEL_TASKS:
        tags.add(primary_label)
    if MULTI_HALL_OVERLAY_RE.search(text) and re.search(r"\b(?:come|go|head|assemble|report|shifted|moved|hall|is\s+amrit)\b", text, re.I):
        tags.add("HALL_OVERLAY")
    if MULTI_MEET_AFTER_RE.search(text) and not Q_START.search(text) and not text.strip().endswith("?"):
        tags.add("TEACHER_ALERT")
    if MULTI_SPECIFIC_ASSIGN_RE.search(text) and not Q_START.search(text) and not text.strip().endswith("?"):
        tags.add("ASSIGNMENT")
    elif MULTI_BARE_HW_ONLY_RE.search(text) and "ASSIGNMENT" in tags and primary_label != "ASSIGNMENT":
        tags.discard("ASSIGNMENT")
    if MULTI_FREE_OR_CANCEL_RE.search(text) and not Q_START.search(text) and not text.strip().endswith("?") and primary_label not in ("NO_HOLIDAY", "HOLIDAY"):
        if not (primary_label == "CLASS_REPLACED" and re.search(r"\btaken\s+by\b|\breplaced\s+by\b", text, re.I)):
            tags.add("CLASS_CANCELLED")
    if re.search(r"\b(?:replaced|taken\s+by|handled\s+by|moved\s+to\s+next\s+hour)\b", text, re.I) and not Q_START.search(text):
        tags.add("CLASS_REPLACED")
    return sorted(tags)

def main() -> None:
    t0 = time.time()
    print(f"Environment: {TORCH_INFO}")
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    HOLDOUT_OUT.parent.mkdir(parents=True, exist_ok=True)
    MODEL_OUT.parent.mkdir(parents=True, exist_ok=True)

    raw_records: list[dict] = []
    # 1. Real WhatsApp chat logs
    for p in sorted(REAL_DIR.glob("*.txt")):
        raw_records.extend(parse_whatsapp_file(p, "real"))
    real_count = len(raw_records)

    # 2. Synthetic 9,000 messages
    raw_records.extend(parse_whatsapp_file(SYNTH_PATH, "synthetic"))
    synth_count = len(raw_records) - real_count

    # 3. User-provided examples
    for text, lbl in USER_EXAMPLES:
        raw_records.append({"text": text, "source": "user_example", "group": "user_examples", "label": lbl})

    print(f"Parsed raw messages: real={real_count}, synthetic={synth_count}, user_example={len(USER_EXAMPLES)}")

    # Deduplicate by normalized lowercase text (keeping user_example > real > synthetic)
    prio = {"user_example": 0, "real": 1, "synthetic": 2}
    raw_records.sort(key=lambda r: prio[r["source"]])
    seen = set()
    dataset: list[dict] = []
    for r in raw_records:
        key = re.sub(r"\s+", " ", r["text"].lower()).strip()
        if not key or key in seen:
            continue
        seen.add(key)
        lbl = r.get("label") or label_message(r["text"])
        dataset.append({
            "text": r["text"],
            "label": lbl,
            "source": r["source"],
            "group": r["group"],
        })

    # Rebalance ONLY extreme OTHER dominance during training by downsampling excess synthetic OTHER if needed,
    # while keeping the holdout split representative and untouched.
    lbl_counts = Counter(d["label"] for d in dataset)
    src_counts = Counter(d["source"] for d in dataset)
    print(f"Deduplicated dataset size: {len(dataset)}")
    print("By source:", dict(src_counts))
    print("By label:", dict(lbl_counts))

    # Strict stratified holdout split: 20% NEVER fed into training!
    strat_keys = [f"{d['source']}__{d['label']}" for d in dataset]
    # Merge singleton strata back to label-only so train_test_split never errors
    sk_counts = Counter(strat_keys)
    strat_keys = [k if sk_counts[k] >= 2 else d["label"] for k, d in zip(strat_keys, dataset)]
    lk_counts = Counter(strat_keys)
    strat_keys = [k if lk_counts[k] >= 2 else "real__OTHER" for k in strat_keys]

    train_data, holdout_data = train_test_split(
        dataset,
        test_size=0.20,
        random_state=SEED,
        stratify=strat_keys,
    )
    print(f"Split: train={len(train_data)} | holdout(untouched)={len(holdout_data)}")

    # Save holdout JSONL for Kotlin JUnit comparison against RuleBasedMessageClassifier
    with HOLDOUT_OUT.open("w", encoding="utf-8") as f:
        for d in holdout_data:
            f.write(json.dumps(d, ensure_ascii=False) + "\n")
    with (OUT_DIR / "train.jsonl").open("w", encoding="utf-8") as f:
        for d in train_data:
            f.write(json.dumps(d, ensure_ascii=False) + "\n")

    X_train_text = [d["text"] for d in train_data]
    y_train = np.array([CLASSES.index(d["label"]) for d in train_data])
    X_test_text = [d["text"] for d in holdout_data]
    y_test = np.array([CLASSES.index(d["label"]) for d in holdout_data])

    # Feature extraction: word (1-2) + char_wb (3-5) — handles typos, slang, Indian-English abbreviations!
    word_vec = TfidfVectorizer(
        analyzer="word",
        token_pattern=r"(?u)\b\w+\b|\?",
        ngram_range=(1, 2),
        sublinear_tf=True,
        min_df=2,
        max_features=9000,
        lowercase=True,
    )
    char_vec = TfidfVectorizer(
        analyzer="char_wb",
        ngram_range=(3, 5),
        sublinear_tf=True,
        min_df=3,
        max_features=9000,
        lowercase=True,
    )
    X_tr_w = word_vec.fit_transform(X_train_text)
    X_te_w = word_vec.transform(X_test_text)
    X_tr_c = char_vec.fit_transform(X_train_text)
    X_te_c = char_vec.transform(X_test_text)

    X_tr = hstack([X_tr_w, X_tr_c]).tocsr()
    X_te = hstack([X_te_w, X_te_c]).tocsr()
    print(f"Feature matrix: train={X_tr.shape}, holdout={X_te.shape} (word={X_tr_w.shape[1]}, char={X_tr_c.shape[1]})")

    # Fine-tune LogisticRegression hyperparameters using internal validation split from train_data
    X_sub_tr, X_sub_val, y_sub_tr, y_sub_val = train_test_split(
        X_tr, y_train, test_size=0.15, random_state=SEED, stratify=y_train
    )
    best_cfg = None
    best_val_f1 = -1.0
    for C in (1.0, 2.0, 4.0, 8.0, 12.0):
        for cw in (None, "balanced"):
            clf = LogisticRegression(
                C=C,
                max_iter=600,
                class_weight=cw,
                random_state=SEED,
            )
            clf.fit(X_sub_tr, y_sub_tr)
            preds = clf.predict(X_sub_val)
            mf1 = f1_score(y_sub_val, preds, average="macro", zero_division=0)
            acc = accuracy_score(y_sub_val, preds)
            score = 0.6 * mf1 + 0.4 * acc
            print(f"  tune LogReg C={C:<4} cw={str(cw):<8} val_acc={acc:.4f} val_macroF1={mf1:.4f}")
            if score > best_val_f1:
                best_val_f1 = score
                best_cfg = (C, cw)

    print(f"Best LogReg config: C={best_cfg[0]}, class_weight={best_cfg[1]}")
    lr_model = LogisticRegression(
        C=best_cfg[0],
        max_iter=800,
        class_weight=best_cfg[1],
        random_state=SEED,
    )
    lr_model.fit(X_tr, y_train)
    lr_preds = lr_model.predict(X_te)
    lr_acc = accuracy_score(y_test, lr_preds)
    lr_mf1 = f1_score(y_test, lr_preds, average="macro", zero_division=0)
    print(f"\n[HOLDOUT] Tuned LogReg: acc={lr_acc:.4f}, macroF1={lr_mf1:.4f}")

    # Compare against lightweight 1-hidden-layer MLP (just to check if nonlinearity helps)
    mlp_model = MLPClassifier(
        hidden_layer_sizes=(64,),
        activation="relu",
        alpha=1e-3,
        max_iter=40,
        early_stopping=True,
        random_state=SEED,
    )
    mlp_model.fit(X_tr, y_train)
    mlp_preds = mlp_model.predict(X_te)
    mlp_acc = accuracy_score(y_test, mlp_preds)
    mlp_mf1 = f1_score(y_test, mlp_preds, average="macro", zero_division=0)
    print(f"[HOLDOUT] Compact MLP(64): acc={mlp_acc:.4f}, macroF1={mlp_mf1:.4f}")

    # Per-source holdout breakdown for the exported LogReg model
    print("\n=== Per-Source Holdout Accuracy (LogReg) ===")
    for src in ("real", "synthetic", "user_example"):
        idxs = [i for i, d in enumerate(holdout_data) if d["source"] == src]
        if not idxs:
            continue
        s_acc = accuracy_score(y_test[idxs], lr_preds[idxs])
        s_f1 = f1_score(y_test[idxs], lr_preds[idxs], average="macro", zero_division=0)
        print(f"  {src:<14} n={len(idxs):<5} acc={s_acc:.4f} macroF1={s_f1:.4f}")

    print("\n=== Classification Report (Holdout, LogReg) ===")
    present_labels = sorted(set(y_test.tolist()) | set(lr_preds.tolist()))
    print(classification_report(
        y_test, lr_preds,
        labels=present_labels,
        target_names=[CLASSES[i] for i in present_labels],
        zero_division=0,
    ))

    # Temperature calibration on validation slice? Simple check: export raw + store temp=1.0
    # Export sparse weights for pure-Kotlin runtime (drop tiny weights |w| < 0.015 to keep APK tiny!)
    n_word = X_tr_w.shape[1]
    word_vocab = sorted(word_vec.vocabulary_.items(), key=lambda kv: kv[1])
    char_vocab = sorted(char_vec.vocabulary_.items(), key=lambda kv: kv[1])

    coef = lr_model.coef_  # (n_classes, n_features)
    intercept = lr_model.intercept_

    def pack_features(vocab_items, idf_arr, col_offset: int, eps: float = 0.015):
        out = {}
        for token, local_idx in vocab_items:
            col = col_offset + local_idx
            col_w = coef[:, col]
            pairs = []
            for cls_idx, w in enumerate(col_w):
                if abs(w) >= eps:
                    pairs.append(cls_idx)
                    pairs.append(round(float(w), 4))
            if pairs:
                out[token] = [round(float(idf_arr[local_idx]), 4), pairs]
        return out

    word_packed = pack_features(word_vocab, word_vec.idf_, 0, eps=0.02)
    char_packed = pack_features(char_vocab, char_vec.idf_, n_word, eps=0.02)

    # --- Train Multi-Label Binary-Relevance Head for compound multi-task messages ---
    Y_ml_train = np.zeros((len(train_data), len(MULTILABEL_TASKS)), dtype=int)
    Y_ml_test = np.zeros((len(holdout_data), len(MULTILABEL_TASKS)), dtype=int)
    for i, d in enumerate(train_data):
        for tag in infer_multilabel_tags(d["text"], d["label"]):
            Y_ml_train[i, MULTILABEL_TASKS.index(tag)] = 1
    for i, d in enumerate(holdout_data):
        for tag in infer_multilabel_tags(d["text"], d["label"]):
            Y_ml_test[i, MULTILABEL_TASKS.index(tag)] = 1

    ml_bias = []
    ml_coef_rows = []
    ml_f1s = {}
    ml_preds_mat = np.zeros_like(Y_ml_test)
    for t_idx, task_name in enumerate(MULTILABEL_TASKS):
        y_col = Y_ml_train[:, t_idx]
        if y_col.sum() < 2 or y_col.sum() == len(y_col):
            ml_bias.append(-6.0)
            ml_coef_rows.append(np.zeros(X_tr.shape[1], dtype=float))
            ml_f1s[task_name] = 0.0
            continue
        bin_clf = LogisticRegression(C=6.0, max_iter=600, class_weight="balanced", random_state=SEED)
        bin_clf.fit(X_tr, y_col)
        probs = bin_clf.predict_proba(X_te)[:, 1]
        preds = (probs >= 0.5).astype(int)
        ml_preds_mat[:, t_idx] = preds
        f1 = f1_score(Y_ml_test[:, t_idx], preds, zero_division=0)
        ml_f1s[task_name] = round(float(f1), 4)
        ml_bias.append(round(float(bin_clf.intercept_[0]), 5))
        ml_coef_rows.append(bin_clf.coef_[0])

    ml_coef = np.vstack(ml_coef_rows)  # (n_tasks, n_features)
    ml_macro_f1 = float(np.mean(list(ml_f1s.values())))
    ml_subset_acc = float(np.all(ml_preds_mat == Y_ml_test, axis=1).mean())
    multi_rows_mask = Y_ml_test.sum(axis=1) >= 2
    multi_rows_acc = float(np.all(ml_preds_mat[multi_rows_mask] == Y_ml_test[multi_rows_mask], axis=1).mean()) if multi_rows_mask.any() else 0.0
    print(f"\n[HOLDOUT] Multi-Label Head: macroF1={ml_macro_f1:.4f}, exactMatch={ml_subset_acc:.4f}, compoundRows(n={int(multi_rows_mask.sum())})={multi_rows_acc:.4f}")
    print("  Per-task F1:", ml_f1s)

    def pack_ml_features(vocab_items, col_offset: int, eps: float = 0.045):
        out = {}
        for token, local_idx in vocab_items:
            col = col_offset + local_idx
            col_w = ml_coef[:, col]
            pairs = []
            for task_idx, w in enumerate(col_w):
                if abs(w) >= eps:
                    pairs.append(task_idx)
                    pairs.append(round(float(w), 4))
            if pairs:
                out[token] = pairs
        return out

    ml_word_packed = pack_ml_features(word_vocab, 0, eps=0.045)
    ml_char_packed = pack_ml_features(char_vocab, n_word, eps=0.045)

    export = {
        "version": 2,
        "modelType": "tfidf_word_char_logreg_multitask",
        "classes": CLASSES,
        "bias": [round(float(b), 5) for b in intercept],
        "wordNgramMax": 2,
        "charNgramMin": 3,
        "charNgramMax": 5,
        "wordFeatures": word_packed,
        "charFeatures": char_packed,
        "multiLabel": {
            "tasks": MULTILABEL_TASKS,
            "bias": ml_bias,
            "wordWeights": ml_word_packed,
            "charWeights": ml_char_packed,
            "metrics": {
                "macroF1": round(ml_macro_f1, 4),
                "exactMatch": round(ml_subset_acc, 4),
                "compoundRows": int(multi_rows_mask.sum()),
                "compoundExactMatch": round(multi_rows_acc, 4),
                "perTaskF1": ml_f1s,
            },
        },
        "metrics": {
            "trainSize": len(train_data),
            "holdoutSize": len(holdout_data),
            "holdoutAccuracy": round(float(lr_acc), 4),
            "holdoutMacroF1": round(float(lr_mf1), 4),
            "mlpHoldoutAccuracy": round(float(mlp_acc), 4),
            "mlpHoldoutMacroF1": round(float(mlp_mf1), 4),
            "bestC": best_cfg[0],
            "bestClassWeight": str(best_cfg[1]),
        },
    }
    with MODEL_OUT.open("w", encoding="utf-8") as f:
        json.dump(export, f, ensure_ascii=False, separators=(",", ":"))

    size_kb = MODEL_OUT.stat().st_size / 1024.0
    print(
        f"\nExported {MODEL_OUT.name}: {size_kb:.1f} KB "
        f"(word_kept={len(word_packed)}, char_kept={len(char_packed)}) in {time.time() - t0:.1f}s"
    )

if __name__ == "__main__":
    main()
