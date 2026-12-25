"""Sanitize exported WhatsApp .txt chats by redacting phone numbers and sensitive data.

Usage:
    python scripts/sanitize_whatsapp_chats.py
    python scripts/sanitize_whatsapp_chats.py --dry-run
    python scripts/sanitize_whatsapp_chats.py --dir "D:\\path\\to\\chats"
"""

from __future__ import annotations

import argparse
import os
import re
from pathlib import Path

DEFAULT_CHAT_DIR = Path(
    r"D:\PhantB\WhatsApp Chat with B 23MAT206 Optimization Techniques"
)

# WhatsApp header: "10/6/25, 12:42 PM - Sender: message" (note optional U+202F narrow no-break space)
HEADER_TILDE_SENDER_RE = re.compile(
    r"^(\d{1,2}/\d{1,2}/\d{2,4},\s+\d{1,2}:\d{2}(?:[\s\u202f\u00a0]*[APap][Mm])?\s*-\s*)~[\s\u202f\u00a0]*([^:\n]+)(:)"
)

# WhatsApp system lines mentioning unsaved tilde-prefixed users or phones
SYSTEM_TILDE_USER_RE = re.compile(
    r"(?<=\s)~[\s\u202f\u00a0]+[^\n,.:;]+?(?=\s+(?:added|removed|left|joined|changed|pinned|deleted|created)\b)"
)

# Unicode bidi-wrapped mentions like @\u2068+91 98765 43210\u2069 or @\u2068Name\u2069
UNICODE_AT_MENTION_RE = re.compile(r"@\u2068[^\u2069\n]+\u2069")

# International phone numbers (e.g. +91 98765 43210, +1-555-234-5678, +44 ...)
INTL_PHONE_RE = re.compile(r"(?<![A-Za-z])\+\d{1,3}[\s\-().]*(?:\d[\s\-().]*){7,13}\d\b")

# Bare 10-digit Indian mobile numbers or 11-digit 0-prefixed numbers (avoiding timestamps/IDs/rolls)
BARE_MOBILE_RE = re.compile(r"(?<![A-Za-z0-9_.\-/:+])(?:0?[6-9]\d{9})(?![A-Za-z0-9_.\-/:])")

# UPI handles (must run before generic email regex)
UPI_ID_RE = re.compile(
    r"\b[A-Za-z0-9._%+\-]{2,}@(?:ok[a-z]+|ybl|ibl|axl|paytm|upi|sbi|icici|hdfcbank|"
    r"kotak|fbl|indus|aubank|axisb|waicici|wahdfcbank|wasbi|waaxis|pingpay|apl|airtel|jio)\b",
    re.IGNORECASE,
)

# Email addresses
EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}\b")

# Full university student registration IDs (e.g. AM.SC.U4CSE25132)
STUDENT_ID_RE = re.compile(r"\bam\.(?:sc|en)\.[ua]\d[a-z]{2,5}\d{4,6}\b", re.IGNORECASE)

# Bank / payment key-value lines
BANK_KV_RE = re.compile(
    r"^(\s*(?:Account\s*(?:Name|Holder|No\.?|Number)|A/?C\s*(?:No\.?|Number|Name)?|"
    r"IFSC(?:\s*Code)?|MICR(?:\s*Code)?|SWIFT(?:\s*Code)?|Bank(?:\s+Name)?|"
    r"Branch(?:\s+Name)?|UPI(?:\s*ID|\s*No\.?)?|GPay|Google\s*Pay|PhonePe|Paytm)"
    r"\s*[:=\-]\s*)(?!\[REDACTED\]$)(.+)$",
    re.IGNORECASE | re.MULTILINE,
)

# Standalone IFSC & PAN identifiers
IFSC_STANDALONE_RE = re.compile(r"\b[A-Z]{4}0[A-Z0-9]{6}\b")
PAN_STANDALONE_RE = re.compile(r"\b[A-Z]{5}\d{4}[A-Z]\b")

# Explicit Aadhaar / ID number labels
GOV_ID_KV_RE = re.compile(
    r"(\b(?:Aadhaar|Aadhar|Passport|Voter\s*ID|PAN(?:\s*No\.?)?)\s*[:=\-#]\s*)([A-Z0-9][A-Z0-9\s\-]{5,20})",
    re.IGNORECASE,
)

# Passcodes / OTPs / Meeting IDs / explicit password values containing tokens/digits
CREDENTIAL_KV_RE = re.compile(
    r"(\b(?:Passcode|Passkey|OTP|Meeting\s*ID|Pin(?:\s*Code)?)\s*[:=\-]\s*)([A-Za-z0-9@#$%^&*_!.\-]{4,})",
    re.IGNORECASE,
)
PASSWORD_TOKEN_KV_RE = re.compile(
    r"(\bPassword\s*[:=\-]\s*)(?=[A-Za-z0-9@#$%^&*_!.\-]*\d)([A-Za-z0-9@#$%^&*_!.\-]{4,})",
    re.IGNORECASE,
)

# Invite links, contact links, live meeting links, and vCard filenames
WA_CONTACT_LINK_RE = re.compile(r"https?://(?:wa\.me|api\.whatsapp\.com/send\?phone=)\S+", re.IGNORECASE)
WA_INVITE_LINK_RE = re.compile(r"https?://chat\.whatsapp\.com/\S+", re.IGNORECASE)
CHAT_INVITE_LINK_RE = re.compile(r"https?://(?:t\.me|discord\.gg)/\S+", re.IGNORECASE)
MEETING_LINK_RE = re.compile(
    r"https?://(?:meet\.google\.com|zoom\.us/j|teams\.microsoft\.com/l/meetup-join)\S+",
    re.IGNORECASE,
)
VCF_FILE_RE = re.compile(r"(?!\[CONTACT_CARD\]\.vcf)[^\s<>:\"/\\|?*\n]+\.vcf\b", re.IGNORECASE)


def sanitize_text(text: str) -> tuple[str, dict[str, int]]:
    """Redact phone numbers and sensitive information from exported chat text."""
    counts: dict[str, int] = {}

    def sub(pattern: re.Pattern[str], repl: str, key: str, src: str) -> str:
        new_text, n = pattern.subn(repl, src)
        if n:
            counts[key] = counts.get(key, 0) + n
        return new_text

    out_lines: list[str] = []
    for line in text.splitlines(keepends=True):
        m = HEADER_TILDE_SENDER_RE.match(line)
        if m:
            line = f"{m.group(1)}[MEMBER]{m.group(3)}{line[m.end():]}"
            counts["tilde_senders"] = counts.get("tilde_senders", 0) + 1
        out_lines.append(line)
    out = "".join(out_lines)

    out = sub(SYSTEM_TILDE_USER_RE, "[MEMBER]", "system_tilde_users", out)
    out = sub(UNICODE_AT_MENTION_RE, "@[MEMBER]", "at_mentions", out)
    out = sub(WA_CONTACT_LINK_RE, "[WHATSAPP_CONTACT_LINK]", "wa_contact_links", out)
    out = sub(WA_INVITE_LINK_RE, "[WHATSAPP_INVITE_LINK]", "wa_invite_links", out)
    out = sub(CHAT_INVITE_LINK_RE, "[CHAT_INVITE_LINK]", "chat_invite_links", out)
    out = sub(MEETING_LINK_RE, "[MEETING_LINK]", "meeting_links", out)
    out = sub(VCF_FILE_RE, "[CONTACT_CARD].vcf", "vcf_files", out)
    out = sub(BANK_KV_RE, r"\1[REDACTED]", "bank_fields", out)
    out = sub(GOV_ID_KV_RE, r"\1[ID_REDACTED]", "gov_ids", out)
    out = sub(CREDENTIAL_KV_RE, r"\1[REDACTED]", "credentials", out)
    out = sub(PASSWORD_TOKEN_KV_RE, r"\1[REDACTED]", "password_tokens", out)
    out = sub(UPI_ID_RE, "[UPI_ID]", "upi_ids", out)
    out = sub(EMAIL_RE, "[EMAIL]", "emails", out)
    out = sub(STUDENT_ID_RE, "[STUDENT_ID]", "student_ids", out)
    out = sub(IFSC_STANDALONE_RE, "[IFSC_REDACTED]", "ifsc_codes", out)
    out = sub(PAN_STANDALONE_RE, "[PAN_REDACTED]", "pan_codes", out)
    out = sub(INTL_PHONE_RE, "[PHONE]", "intl_phones", out)
    out = sub(BARE_MOBILE_RE, "[PHONE]", "bare_phones", out)

    return out, counts


def sanitize_directory(target_dir: Path, dry_run: bool = False) -> None:
    txt_files = sorted(target_dir.glob("*.txt"))
    if not txt_files:
        raise FileNotFoundError(f"No .txt files found in {target_dir}")

    print(f"Scanning {len(txt_files)} file(s) in: {target_dir}")
    for file_path in txt_files:
        raw = file_path.read_text(encoding="utf-8", errors="replace")
        cleaned, counts = sanitize_text(raw)
        if not dry_run and cleaned != raw:
            tmp_path = file_path.with_suffix(".txt.tmp")
            tmp_path.write_text(cleaned, encoding="utf-8", newline="")
            os.replace(tmp_path, file_path)
        summary = ", ".join(f"{k}={v}" for k, v in sorted(counts.items())) or "no changes"
        action = "[DRY-RUN]" if dry_run else "[UPDATED]"
        print(f"  {action} {file_path.name}: {summary}")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="Sanitize phone numbers and sensitive info in WhatsApp chat exports."
    )
    parser.add_argument(
        "--dir",
        type=Path,
        default=DEFAULT_CHAT_DIR,
        help="Directory containing exported WhatsApp .txt files",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Report counts without modifying files on disk",
    )
    args = parser.parse_args()
    sanitize_directory(args.dir, dry_run=args.dry_run)


if __name__ == "__main__":
    main()
