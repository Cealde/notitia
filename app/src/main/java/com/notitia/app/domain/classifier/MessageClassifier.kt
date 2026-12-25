package com.notitia.app.domain.classifier

import com.notitia.app.data.local.MessageCategory
import com.notitia.app.domain.timetable.HallEventParser
import com.notitia.app.domain.timetable.RollNumberMatcher
import com.notitia.app.domain.timetable.RoomExtractor
import com.notitia.app.domain.timetable.SubjectMatcher
import com.notitia.app.domain.timetable.TimetableCancellationEngine
import java.time.ZoneId

data class ClassificationResult(
    val category: MessageCategory,
    val cancellationScore: Int,
    val assignmentScore: Int,
    val isReminder: Boolean = false,
    val isExtension: Boolean = false,
    val dueDateText: String? = null,
    val dueAtMillis: Long? = null
)

interface MessageClassifierEngine {
    fun classify(text: String, referenceTimestampMillis: Long): ClassificationResult
}

class RuleBasedMessageClassifier(
    private val zoneId: ZoneId = ZoneId.systemDefault()
) : MessageClassifierEngine {

    private val questionStartRegex = Regex(
        """^(is|are|will|did|does|do|can|could|anyone|what|when|where|how|why)\b""",
        RegexOption.IGNORE_CASE
    )

    // CLASS_CANCELLED signals
    private val cancelStrongPrimary = Regex(
        """\b(class(?:es)?|lec(?:ture)?s?|lab|session|periods?|hrs?|hours?)\s+(is\s+|are\s+)?(cancel(l)?ed|off|called\s+off|postponed|rescheduled)\b""",
        RegexOption.IGNORE_CASE
    )
    private val cancelStrongWithGap = Regex(
        """\b(?:class(?:es)?|lec(?:ture)?s?|session|periods?|advisory\s+(?:meeting|hour)|cir(?:\s+hour)?|lab(?!\s*(?:report|sheet|record|assignment|work|exam|viva)))\b[^.?!\n]{0,40}\b(?:is\s+|are\s+)?(?:cancel(l)?ed|called\s+off|postponed|rescheduled)\b(?!\s*(?:to|till|until|by|for)\s+(?:the\s+)?(?:(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)\s+)?(?:[1-9](?:st|nd|rd|th)?(?:\s*(?:&|and|,|-|to)\s*[1-9](?:st|nd|rd|th)?)?\s*(?:hr|hrs|hour|hours|period|periods|p)\b|\d{1,2}[:.]\d{2}))""",
        RegexOption.IGNORE_CASE
    )
    private val freeAfterLunchRegex = Regex(
        """\b(?:all\s+)?(?:hours?|periods?|classes?)\s+(?:are|is|will\s+be)\s+(?:free|cancel(?:l)?ed)\s+after\s+(?:lunch(?:\s+break)?|lb)\b|\bclass(?:es)?\s+(?:are\s+|is\s+)?cancel(?:l)?ed\s+after\s+[a-z0-9]{2,15}\b""",
        RegexOption.IGNORE_CASE
    )
    private val lunchMoveToNextHourRegex = Regex(
        """\b(?:lunch(?:\s+break)?|lb)\s+(?:is\s+)?(?:moved|shifted|post-?poned|pre-?poned)\s+(?:to|for)\s+(?:the\s+)?next\s+(?:hr|hour|period)\b""",
        RegexOption.IGNORE_CASE
    )
    private val moveToNextHourRegex = Regex(
        """\b(?:is\s+)?(?:moved|shifted|post-?poned)\s+(?:to|for)\s+(?:the\s+)?next\s+(?:hr|hour|period)\b""",
        RegexOption.IGNORE_CASE
    )
    private val cancelWontBePossibleRegex = Regex(
        """\b(?:won'?t|will\s+not|not|can'?t|cannot|couldn'?t)\s+(?:be\s+)?possible\s+to\s+cancel\b""",
        RegexOption.IGNORE_CASE
    )
    private val subjectTakingClauseRegex = Regex(
        """(?:^|[\n.;])\s*[^.\n;]*\b(?:will\s+be|is\s+moved\s+to|moved\s+to|pre-?poned\s+to|post-?poned\s+to|instead\s+of)\b[^.\n;]*$""",
        RegexOption.IGNORE_CASE
    )
    private val cancelAfterTimeRegex = Regex(
        """(?:\b(?:class(?:es)?|lectures?|periods?|labs?|college|all\s+classes)\b[^.?!\n]{0,24}\b(?:cancel(l)?ed|off)\s+after|\bno\s+class(?:es)?\s+after)\s+\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val classesTillCutoffRegex = Regex(
        """\b(?:class(?:es)?|lectures?|college)(?:\s+(?:today|tomorrow|tomm|tmrw|tmw|on\s+(?:(?:coming|next|this)\s+)?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|\d{1,2}(?:st|nd|rd|th)?(?:\s+[a-z]{3,9})?)))?\s+(?:(?:is|are|will\s+be)\s+)?(?:only\s+)?(?:till|until|up\s*to)\s+\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val classesFromCutoffRegex = Regex(
        """\b(?:class(?:es)?|lectures?|college)\s+(?:(?:is|are|will\s+be)\s+)?(?:only\s+)?(?:from|starts?\s+(?:at|from)|starting\s+(?:at|from)|begins?\s+(?:at|from))\s+\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?(?!\s*(?:to|-|–)\s*\d)|\bcome\s+to\s+(?:college|clg|class)\s+(?:by|at)\s+\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?(?:\s+only)?\b""",
        RegexOption.IGNORE_CASE
    )
    private val labTheorySwapRegex = Regex(
        """\b(?:lab(?:\s+sessions?)?|theory)\b[^.\n]{0,20}\b(?:is|are|will\s+be(?:\s+utilized\s+for)?|converted\s+to|changed\s+to)\s+(?:[a-z0-9]{2,14}\s+)?(?:theory|lab)\b""",
        RegexOption.IGNORE_CASE
    )
    private val pluralClassesTillRegex = Regex(
        """\bclasses\s+(?:(?:is|are|will\s+be)\s+)?(?:only\s+)?(?:till|until|up\s*to)\s+\d{1,2}(?:[:.]\d{2})?(?:\s*(?:am|pm))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val replacementMoveToRegex = Regex(
        """\b(?:pre-?poned|post-?poned|shifted|moved|rescheduled)\s+(?:to|for|at)\s+(?:the\s+)?(?:(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|today|tomorrow|tomm|tmrw|tmw)(?:'s)?\s+)?(?:[1-9](?:st|nd|rd|th)?(?:\s*(?:&|and|,|-|to)\s*[1-9](?:st|nd|rd|th)?)?\s*(?:hr|hrs|hour|hours|period|periods)|(?:first|last)\s*(?:hr|hour|period)|(?:period|hr|hour|p)\s*[1-9]|(?:tutorial|advisory)(?:\s+(?:hr|hrs|hour|hours|period|periods|meeting))?|\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val replacementExplicitRegex = Regex(
        """\b(?:instead\s+of|replaced\s+(?:with|by)|in\s+place\s+of|will\s+take\s+(?:the\s+)?[1-9](?:st|nd|rd|th)?\s*(?:hr|hrs|hour|hours|period|periods)|extra\s+class)\b""",
        RegexOption.IGNORE_CASE
    )
    private val advisoryActivateRegex = Regex(
        """\badvisory(?:\s+(?:meeting|meet|hour|session))?\b[^.\n]{0,35}\b(?:on\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)|today|tomorrow|tomm|tmrw|tmw|mandatory|compulsory|present|attend|important|at\s+\d)\b|\badvisory\s+(?:meeting|meet|hour|session)\b|\b(?:mandatory|compulsory)\b[^.\n]{0,30}\badvisory\b""",
        RegexOption.IGNORE_CASE
    )
    private val willBeFreeRegex = Regex(
        """\b(?:[1-9](?:st|nd|rd|th)?|first|last)\s*(?:hr|hrs|hour|hours|period|periods)\s+(?:will\s+be|is|are)\s+free\b(?!\s+elective\b)|\b(?:(?:tutorial|advisory|lab|theory|class|lecture)(?:\s+(?:hr|hrs|hour|hours|period|meeting))?|23[a-z]{3}\d{3}|22[a-z]{3}\d{3})\b[^.\n]{0,24}\b(?:will\s+be|is|are)\s+free\b(?!\s+elective\b)""",
        RegexOption.IGNORE_CASE
    )
    private val takenByFacultyRegex = Regex(
        """\b(?:is\s+|are\s+|will\s+be\s+)?(?:being\s+)?(?:taken|handled|conducted|covered)\s+by\b\s+(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val isNowSubjectSwapRegex = Regex(
        """\b(?:is|are|will\s+be)\s+(?:now\s+)?(?!not\b|no\b|cancel(?:l)?ed\b|off\b|free\b(?!\s+elective\b)|holiday\b|postponed\b|rescheduled\b|online\b|as\s+usual\b|on\s+leave\b|absent\b|sick\b|ill\b|unwell\b|busy\b|unavailable\b|there\b|mandatory\b|compulsory\b|extended\b|due\b)(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val timeRangeRegex = Regex(
        """\b(?:from\s+)?\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?\s*(?:to|-|–)\s*\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val singleClockCueRegex = Regex(
        """\b(?:at|from)\s+\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?\b|\b\d{1,2}[:.]\d{2}\s*(?:am|pm)\b""",
        RegexOption.IGNORE_CASE
    )
    private val atClockNotTillRegex = Regex(
        """\bat\s+\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val roomSchedulePhraseRegex = Regex(
        """\b(?:class\s*rooms?|room\s*(?:is|changed|shifted|moved|:)|(?:class|lecture|hour|lab|tutorial)\s+(?:is\s+|will\s+be\s+)?(?:held\s+)?(?:in|at|shifted\s+to|moved\s+to|taken\s+in))\b""",
        RegexOption.IGNORE_CASE
    )
    private val comeToRoomVenueRegex = Regex(
        """\b(?:come|go|shift|shifted|move|moved|head(?:\s+over)?)\s+(?:to|into)\s+(?:room\s+|classroom\s+)?[ASN]-?\d{3}[A-Da-d]?\b""",
        RegexOption.IGNORE_CASE
    )
    private val subjectInRoomRegex = Regex(
        """\b(?:in|at|@|to|room\s*[:=-]?)\s+[ASN]-?\d{3}[A-Da-d]?\b""",
        RegexOption.IGNORE_CASE
    )
    private val casualMeetOrSitRegex = Regex(
        """\b(?:sit|sitting|meet|meeting|wait|waiting|left\s+my|found)\b""",
        RegexOption.IGNORE_CASE
    )
    private val teacherCallInRegex = Regex(
        """\b(?:meet\s+(?:me|sir|ma'?am|mam|madam|miss|dr\.?|mr\.?|ms\.?|mrs\.?|[a-z]{2,16}\s+(?:sir|ma'?am|mam|madam|miss))|come\s+(?:and\s+)?(?:see|meet)\s+me|see\s+me|visit\s+me|approach\s+(?:me|us)|to\s+meet\s+me)\b""",
        RegexOption.IGNORE_CASE
    )
    private val teacherComeRoomRegex = Regex(
        """\bcome\s+to\s+(?:my\s+cabin|cabin|staff\s*room|[ASN]-?\d{3}[A-Da-d]?|\d+(?:st|nd|rd|th)?\s+floor\s+lab)\b""",
        RegexOption.IGNORE_CASE
    )
    private val optionalInviteRegex = Regex(
        """\b(?:if\s+you(?:'d)?\s+like\s+to|if\s+you\s+have\s+any\s+doubts|feel\s+free\s+to|you\s+(?:may|can)\s+(?:come|clarify|collect)|have\s+the\s+right\s+to)\b""",
        RegexOption.IGNORE_CASE
    )
    private val testExamStrongRegex = Regex(
        """\b(?:interim(?:\s+(?:test|exam))?|class\s+test(?:\s*[123])?|test\s+paper(?:\s*[123])?|(?:final\s+)?lab\s+exam(?:ination)?|mid-?(?:term|sem)(?:\s+exam)?|end-?\s*sem(?:\s+exam)?)\b|(?:\b(?:23mat216|23cse211|23cse213|23cse214|23cse401|23lse211|22adm211|os|operating\s+systems?|ai|artificial\s+intelligence|daa|dsa|coa|prob(?:ability)?|ramayana|iam|literature|malayalam|sanskrit|bhagavad\s+gita|business\s+comm(?:unication)?|short\s+stories)\b[^.\n]{0,35}\btest\b|\btest\b[^.\n]{0,25}\b(?:on|at|date|syllabus|portions?)\b)""",
        RegexOption.IGNORE_CASE
    )
    private val assignmentDominantForTestRegex = Regex(
        """\b(assignment|labsheet|lab\s*sheet|homework|hw|upload\s+(?:on|to)|leetcode)\b""",
        RegexOption.IGNORE_CASE
    )
    private val singleTillWithHandoffRegex = Regex(
        """\b(?:till|until|up\s*to)\s+\d{1,2}[:.]\d{2}(?:\s*(?:am|pm))?\b[^.\n]*\b(?:then|after\s+that|followed\s+by)\b""",
        RegexOption.IGNORE_CASE
    )
    private val cancelStrongHourOrSubject = Regex(
        """\b\d{1,2}(?:st|nd|rd|th)?\s*(?:hr|hrs|hour|hours|period|p)\b.*\b(cancel(l)?ed|called\s+off|postponed|rescheduled)\b|\b[1-9](?:st|nd|rd|th)\s+(?:is\s+|are\s+|stands?\s+)?(cancel(l)?ed|called\s+off)\b""",
        RegexOption.IGNORE_CASE
    )
    private val cancelStrongNoClass = Regex(
        """\bno\s+(?:(?:[a-z0-9]{2,15}\s+){1,2}classes|(?:[a-z0-9]{2,15}\s+){0,2}(?:class|lec(?:ture)?s?|lab|tutorial))\b""",
        RegexOption.IGNORE_CASE
    )
    private val cancelStrongWontTake = Regex(
        """\bwon'?t\s+(?:be\s+)?tak(?:e|ing)\b(?:\s+(?:the\s+|our\s+|today'?s\s+|tomorrow'?s\s+)?(?:[a-z0-9]{2,12}\s+){0,2}(?:class(?:es)?|lec(?:ture)?|lab|session|period))?""",
        RegexOption.IGNORE_CASE
    )
    private val cancelMediumFacultyAbsent = Regex(
        """\b(?:sir|ma'?am|mam|madam|miss|prof(?:essor)?)\b[^.?!\n]{0,20}\b(?:absent|on\s+leave|sick|not\s+coming)\b|\b[a-z]{2,14}\s+(?:sir|ma'?am|mam|madam|miss)\s+(?:is\s+)?(?:absent|on\s+leave|sick|not\s+coming)\b""",
        RegexOption.IGNORE_CASE
    )
    private val cancelMediumFreePeriod = Regex(
        """\bfree\s+period\b""",
        RegexOption.IGNORE_CASE
    )
    private val classAtHallPhraseRegex = Regex(
        """\bclass(?:es)?\s+(?:is\s+|are\s+|will\s+be\s+)?(?:at|in)\s+""",
        RegexOption.IGNORE_CASE
    )
    private val cancelNegative = Regex(
        """\b(not\s+cancel(l)?ed|still\s+on|will\s+be\s+held)\b""",
        RegexOption.IGNORE_CASE
    )

    // ASSIGNMENT & SUBMISSION EXTENSION signals
    private val assignmentStrong = Regex(
        """\b(assignment|homework|hw|labsheet|lab\s*sheet|submission|submit|deadline|due\s+(by|on|date)|lab\s*report|upload\s+(on|to)\s+(canvas|classroom|moodle|teams))\b""",
        RegexOption.IGNORE_CASE
    )
    private val institutionalSurveyRegex = Regex(
        """\binstitutional\s+(?:faculty|facilities|feedback|course|student)?\s*survey\b""",
        RegexOption.IGNORE_CASE
    )
    private val mandatorySubmissionRegex = Regex(
        """\bmandatory\b[^.\n]{0,80}\b(?:form|survey|submission|submit|complete|completion|upload|register|registration)\b|\b(?:form|survey|google\s*form|microsoft\s*forms?|submission|initiative)\b[^.\n]{0,90}\bmandatory\b""",
        RegexOption.IGNORE_CASE
    )
    private val promoOrExternalEventRegex = Regex(
        """(?:\b(?:webinar|seminar|symposium|hackathon|fest|workshop|bootcamp|conclave|colloquium|meetup|forum|career\s+prep|info(?:rmation)?\s+session|event\s+details|panel\s+members|moderator|invit(?:es|ing)\s+you|pleased\s+to\s+announce|study\s+abroad|dual\s+degrees|international\s+programs|exchange\s+service|career\s+talk|guest\s+talk|competitive\s+examinations|exciting\s+prizes|goodies|register\s+now)\b|(?:^|\n)\s*(?:venue|topic)\s*:)""",
        RegexOption.IGNORE_CASE
    )
    private val assignmentHomeworkPractice = Regex(
        """\b(?:work\s*out|solve|practice|attempt)\b[^.\n]{0,45}\b(?:questions?|probs?|problems?|exercises?|\d+\s*q)\b""",
        RegexOption.IGNORE_CASE
    )
    private val assignmentLabOrTutorial = Regex(
        """\b(?:(?<!\bos\s)lab(?!\s*(?:class|session|sessions|hour|hr|period|till|until|from|on|at|moved|pre-?poned|post-?poned|shifted|instead|is|are|will|as|for|to)\b)|tutorial(?!\s*(?:hour|hr|period|class|session)\b))\b""",
        RegexOption.IGNORE_CASE
    )
    private val assignmentMedium = Regex(
        """\b(quiz|project|viva|record|observation|writeup)\b""",
        RegexOption.IGNORE_CASE
    )

    private val extensionRegex = Regex(
        """\b(submission\s+(?:is\s+)?extended|deadline\s+(?:is\s+)?extended|date\s+(?:is\s+)?extended|extended\s+(?:till|until|to|by)|new\s+deadline|last\s+date\s+(?:for\s+submission|is)|(?:assignment|homework|hw|submission|deadline|record|report|labsheet)\b.*\b(?:postponed|shifted|moved)\s+(?:till|until|to))\b""",
        RegexOption.IGNORE_CASE
    )
    private val calendarDateExtensionRegex = Regex(
        """\b(?:assignment|homework|hw|lab(?:sheet)?|submission|deadline|record|report|tutorial)\b[^.\n]*\b(?:postponed|shifted|moved|extended)\s+(?:till|until|to|for)\s+(?:the\s+)?(?:\d{1,2}(?:st|nd|rd|th)?\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*|(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\s+\d{1,2}(?:st|nd|rd|th)?|\d{1,2}[/-]\d{1,2}(?:[/-]\d{2,4})?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val bringNotebookOnlyRegex = Regex(
        """\b(?:bring|carry|come\s+with|don'?t\s+forget\s+to\s+bring)\b[^.\n]{0,65}\b(?:laptops?|chargers?|(?:observation|lab|homework|hw|assignment|tutorial|rough|fair)?\s*(?:note\s*books?|books?|manuals?|cop(?:y|ies)|records?|sheets?|calculators?|graph(?:\s*papers?|\s*sheets?)?))\b|\bno\s+laptop\s*,\s*no\s+lab\b""",
        RegexOption.IGNORE_CASE
    )

    private val reminderRegex = Regex(
        """\b(gentle\s+reminder|friendly\s+reminder|reminder|remind|don'?t\s+forget|last\s+day|final\s+call|re-?submit)\b""",
        RegexOption.IGNORE_CASE
    )

    // NO_HOLIDAY / Working day signals
    private val noHolidayStrongRegex = Regex(
        """\b(no\s+holidays?|not\s+a\s+holiday|holidays?\s+(?:is\s+|are\s+)?cancel(l)?ed|there\s+(?:is|are)\s+class(?:es)?(?:\s+on)?|class(?:es)?\s+(?:is|are)\s+on|classes\s+will\s+be\s+held|classes\s+will\s+be\s+conducted(?=\s+(?:on\s+(?:(?:coming|next|this)\s+)?(?:saturday|sunday|\d{1,2})|as\s+per\b))|working\s+day)\b""",
        RegexOption.IGNORE_CASE
    )
    private val classesOnSoftRegex = Regex(
        """(?<!\bno\s)\bclass(?:es)?\s+on\b""",
        RegexOption.IGNORE_CASE
    )

    // HOLIDAY / No-classes day-off signals
    private val holidayRegex = Regex(
        """\b((?:is\s+a\s+|declared\s+(?:a\s+)?|official\s+)?holiday|no\s+classes|college\s+(?:is\s+)?closed|campus\s+(?:is\s+)?closed)\b""",
        RegexOption.IGNORE_CASE
    )

    override fun classify(text: String, referenceTimestampMillis: Long): ClassificationResult {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return ClassificationResult(
                category = MessageCategory.OTHER,
                cancellationScore = 0,
                assignmentScore = 0
            )
        }

        // Stage 1: Question vs. Statement Disambiguation (Run First!)
        if (trimmed.endsWith("?") || questionStartRegex.containsMatchIn(trimmed)) {
            return ClassificationResult(
                category = MessageCategory.QUESTION,
                cancellationScore = 0,
                assignmentScore = 0
            )
        }

        val rollEval = RollNumberMatcher.evaluate(trimmed, activeBatchId = "B", userRollNumber = null)
        if (rollEval.isAttendanceChatter) {
            return ClassificationResult(
                category = MessageCategory.OTHER,
                cancellationScore = 0,
                assignmentScore = 0
            )
        }

        val subjectAnalysis = SubjectMatcher.analyze(trimmed)
        val hasReplacementMove = replacementMoveToRegex.containsMatchIn(trimmed)
        val hasExplicitReplacement = replacementExplicitRegex.containsMatchIn(trimmed)
        val hasPeriodNumber = TimetableCancellationEngine.extractPeriodNumbersStatic(trimmed).isNotEmpty() ||
            TimetableCancellationEngine.extractRelativeNextHoursCount(trimmed) != null
        val hasTimeRange = timeRangeRegex.containsMatchIn(trimmed)
        val hasRoomMention = RoomExtractor.extractRooms(trimmed).isNotEmpty()
        val hasSingleClockCue = singleClockCueRegex.containsMatchIn(trimmed)
        val isRoomOnlyShift = hasRoomMention && Regex(
            """\b(?:shifted|moved|rescheduled)\s+(?:to|into)\s+(?:room\s+|classroom\s+)?(?:[ASN]-?\d{3}|\d{3})\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(trimmed)
        val hasCancellationWords = Regex(
            """\b(cancel(l)?ed|called\s+off|no\s+class|no\s+lecture|no\s+lab|absent|on\s+leave)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(trimmed)

        val isCalendarDateExtension = !hasPeriodNumber && !hasTimeRange && calendarDateExtensionRegex.containsMatchIn(trimmed)
        val hasHolidaySignal = holidayRegex.containsMatchIn(trimmed)

        // Compute cancellation score early so "Class on Saturday is cancelled" doesn't misclassify
        var cancelScore = 0
        val hasCutoffCancel = cancelAfterTimeRegex.containsMatchIn(trimmed) ||
            freeAfterLunchRegex.containsMatchIn(trimmed) ||
            ((subjectAnalysis.subjectCodes.isEmpty() || hasCancellationWords) && classesFromCutoffRegex.containsMatchIn(trimmed)) ||
            ((subjectAnalysis.subjectCodes.isEmpty() || hasCancellationWords || pluralClassesTillRegex.containsMatchIn(trimmed)) &&
                classesTillCutoffRegex.containsMatchIn(trimmed))

        if (!hasReplacementMove && !isRoomOnlyShift && !isCalendarDateExtension && !cancelWontBePossibleRegex.containsMatchIn(trimmed) && (
                cancelStrongPrimary.containsMatchIn(trimmed) ||
                    cancelStrongHourOrSubject.containsMatchIn(trimmed) ||
                    cancelStrongWithGap.containsMatchIn(trimmed) ||
                    (hasPeriodNumber && hasCancellationWords)
                )
        ) {
            cancelScore += 3
        }
        if (hasCutoffCancel) {
            cancelScore += 3
        }
        val noLaptopNoLab = Regex("""\bno\s+laptop\s*,\s*no\s+lab\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        if (!hasCutoffCancel && !noLaptopNoLab && cancelStrongNoClass.containsMatchIn(trimmed)) {
            cancelScore += 3
        }
        if (cancelStrongWontTake.containsMatchIn(trimmed)) {
            cancelScore += 3
        }
        if (cancelMediumFacultyAbsent.containsMatchIn(trimmed)) {
            cancelScore += if (subjectAnalysis.subjectCodes.isNotEmpty() || Regex("""\b(today|tomorrow|tomm|tmrw)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) 3 else 2
        }
        if (cancelMediumFreePeriod.containsMatchIn(trimmed)) {
            cancelScore += 2
        }
        if (!hasCutoffCancel && cancelNegative.containsMatchIn(trimmed)) {
            cancelScore -= 3
        }

        // Check NO_HOLIDAY / "classes on <date>" override before HOLIDAY & CLASS_CANCELLED
        if (noHolidayStrongRegex.containsMatchIn(trimmed) ||
            (cancelScore <= 0 && !hasReplacementMove && !hasExplicitReplacement &&
                !hasHolidaySignal &&
                subjectAnalysis.subjectCodes.isEmpty() &&
                classesOnSoftRegex.containsMatchIn(trimmed))
        ) {
            return ClassificationResult(
                category = MessageCategory.NO_HOLIDAY,
                cancellationScore = 0,
                assignmentScore = 0
            )
        }

        // Check HOLIDAY / "no classes" signals (skip when message is a time cutoff like "No classes after 1:20")
        if (!hasCutoffCancel && hasHolidaySignal) {
            return ClassificationResult(
                category = MessageCategory.HOLIDAY,
                cancellationScore = 0,
                assignmentScore = 0
            )
        }

        val isBareHomeworkOnly = isOnlyBareHomework(trimmed)
        val hasExplicitMandatoryOrSurvey = institutionalSurveyRegex.containsMatchIn(trimmed) ||
            mandatorySubmissionRegex.containsMatchIn(trimmed)
        val hasCoreAssignmentKeyword = (!isBareHomeworkOnly && assignmentStrong.containsMatchIn(trimmed)) ||
            assignmentHomeworkPractice.containsMatchIn(trimmed) ||
            hasExplicitMandatoryOrSurvey ||
            Regex("""\blab\s*(?:#|no\.?)?\s*\d+\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        val isPromoOrExternalEvent = promoOrExternalEventRegex.containsMatchIn(trimmed) &&
            !hasExplicitMandatoryOrSurvey &&
            !assignmentHomeworkPractice.containsMatchIn(trimmed) &&
            !Regex("""\b(assignment|homework|hw|labsheet|lab\s*sheet|lab\s*report)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)

        val takenByMatch = takenByFacultyRegex.find(trimmed)
        val hasTakenBySwap = takenByMatch != null &&
            SubjectMatcher.analyze(takenByMatch.groupValues[1]).subjectCodes.isNotEmpty()
        val isNowSwapMatch = if (!hasTakenBySwap && !hasCancellationWords && !cancelMediumFacultyAbsent.containsMatchIn(trimmed)) {
            isNowSubjectSwapRegex.find(trimmed)
        } else {
            null
        }
        val hasIsNowSubjectSwap = isNowSwapMatch != null && run {
            val lhs = trimmed.substring(0, isNowSwapMatch.range.first)
            val rhs = isNowSwapMatch.groupValues[1]
            val lhsHasSlot = SubjectMatcher.analyze(lhs).subjectCodes.isNotEmpty() ||
                Regex("""\b(?:tutorial|advisory|lab|theory)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lhs)
            val rhsHasTarget = SubjectMatcher.analyze(rhs).subjectCodes.isNotEmpty()
            lhsHasSlot && rhsHasTarget && !assignmentStrong.containsMatchIn(rhs)
        }
        val hasSlotSwapCue = hasTakenBySwap || hasIsNowSubjectSwap

        val hasStrongAssignmentCue = hasCoreAssignmentKeyword
        val isBringOnlyMessage = bringNotebookOnlyRegex.containsMatchIn(trimmed) &&
            !hasStrongAssignmentCue &&
            !extensionRegex.containsMatchIn(trimmed) &&
            !isCalendarDateExtension

        var assignmentScore = 0
        if (hasCoreAssignmentKeyword && !(isPromoOrExternalEvent && !hasExplicitMandatoryOrSurvey)) {
            assignmentScore += 3
        }
        if (!isBringOnlyMessage && cancelScore <= 0 && !isPromoOrExternalEvent && !hasReplacementMove && !hasExplicitReplacement && !hasSlotSwapCue && !hasPeriodNumber && !hasTimeRange && assignmentLabOrTutorial.containsMatchIn(trimmed)) {
            assignmentScore += 3
        } else if (!isBringOnlyMessage && cancelScore <= 0 && !isPromoOrExternalEvent && !hasSlotSwapCue && hasStrongAssignmentCue && assignmentLabOrTutorial.containsMatchIn(trimmed)) {
            assignmentScore += 3
        }
        if (!isPromoOrExternalEvent && assignmentMedium.containsMatchIn(trimmed) && !(bringNotebookOnlyRegex.containsMatchIn(trimmed) && !hasStrongAssignmentCue)) {
            assignmentScore += 2
        }
        val isExtension = extensionRegex.containsMatchIn(trimmed) || isCalendarDateExtension
        if (isExtension) {
            assignmentScore += 3
        }
        val isReminder = reminderRegex.containsMatchIn(trimmed) || isExtension
        val parsedDuePreview = DueDateParser.parse(trimmed, referenceTimestampMillis, zoneId)
        if (!isPromoOrExternalEvent && isReminder && !isExtension && (assignmentScore > 0 || parsedDuePreview != null)) {
            assignmentScore += 2
        } else if (!isPromoOrExternalEvent && assignmentScore > 0 && parsedDuePreview != null) {
            // Boost medium assignment terms like "DSA viva on Monday" or "AI quiz tomorrow" when paired with a date/day
            assignmentScore += 1
        }

        val hasMultiSentenceReplacementClause = trimmed.contains('\n') || trimmed.contains('.')
        val hasSeparateAddedOrMovedClause = !isPromoOrExternalEvent && hasMultiSentenceReplacementClause &&
            trimmed.split(Regex("""[\r\n.;]+""")).any { clause ->
                val c = clause.trim()
                if (c.isEmpty()) return@any false
                val cCancel = Regex("""\b(cancel(l)?ed|called\s+off|no\s+class|absent)\b""", RegexOption.IGNORE_CASE).containsMatchIn(c)
                if (cCancel) return@any false
                val cHasMove = replacementMoveToRegex.containsMatchIn(c) || replacementExplicitRegex.containsMatchIn(c)
                val cHasTimeOrPeriod = TimetableCancellationEngine.extractPeriodNumbersStatic(c).isNotEmpty() ||
                    timeRangeRegex.containsMatchIn(c) ||
                    singleClockCueRegex.containsMatchIn(c)
                val cHasSubjAndHour = SubjectMatcher.analyze(c).subjectCodes.isNotEmpty() && cHasTimeOrPeriod
                val cHasRoomAndHourOrSubj = RoomExtractor.extractRooms(c).isNotEmpty() &&
                    (cHasTimeOrPeriod || SubjectMatcher.analyze(c).subjectCodes.isNotEmpty())
                cHasMove || cHasSubjAndHour || cHasRoomAndHourOrSubj
            }

        val hasAdvisoryActivation = advisoryActivateRegex.containsMatchIn(trimmed) && !hasCancellationWords
        val hasLabTheorySwap = labTheorySwapRegex.containsMatchIn(trimmed) && !hasCancellationWords
        val hasCancelNegation = cancelNegative.containsMatchIn(trimmed)
        val hasCasualMeetOrSit = casualMeetOrSitRegex.containsMatchIn(trimmed) && !hasPeriodNumber && !hasTimeRange
        val hasActiveChangeCue = hasReplacementMove ||
            hasExplicitReplacement ||
            hasLabTheorySwap ||
            hasAdvisoryActivation ||
            Regex("""\b(?:shifted|moved|venue\s+change|extra\s+(?:hour|class)|instead\s+of|rescheduled|pre-?poned|post-?poned|swapped?|swap)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        val isAsUsualOnly = Regex("""\bas\s+usual\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) && !hasActiveChangeCue
        val hasHallName = RoomExtractor.extractHallName(trimmed) != null
        val isMissedTest = !isPromoOrExternalEvent &&
            !hasReplacementMove &&
            !isExtension &&
            MissedTestDetector.isMissedTestMessage(trimmed)
        val isTeacherMeetAlert = !isMissedTest && !hasCancellationWords && !isPromoOrExternalEvent &&
            (teacherCallInRegex.containsMatchIn(trimmed) ||
                (rollEval.hasRollTargeting && teacherComeRoomRegex.containsMatchIn(trimmed))) &&
            !(optionalInviteRegex.containsMatchIn(trimmed) && !rollEval.hasRollTargeting)
        val hallSessionDetected = hasHallName &&
            !isMissedTest &&
            !isPromoOrExternalEvent &&
            assignmentScore < 3 &&
            HallEventParser.parseHallSession(
                trimmed,
                ignoreElectiveDemographicFilter = true,
                ignoreRollNumberFilter = true,
                referenceTime = java.time.Instant.ofEpochMilli(referenceTimestampMillis).atZone(zoneId).toLocalTime()
            )?.let { !it.isVenueChange } == true
        val hasSelfLearningHallVenue = hasHallName &&
            "SELF_LEARNING" in subjectAnalysis.subjectCodes &&
            !hasCancellationWords
        val hasRoomScheduleCue = hasRoomMention &&
            !isAsUsualOnly &&
            !isTeacherMeetAlert &&
            !hallSessionDetected &&
            !hasCancellationWords &&
            !hasCancelNegation &&
            !hasCasualMeetOrSit &&
            (hasPeriodNumber || hasTimeRange || hasSingleClockCue ||
                hasSelfLearningHallVenue ||
                (!rollEval.hasRollTargeting && comeToRoomVenueRegex.containsMatchIn(trimmed)) ||
                (subjectAnalysis.subjectCodes.isNotEmpty() && subjectInRoomRegex.containsMatchIn(trimmed)) ||
                (hasHallName && classAtHallPhraseRegex.containsMatchIn(trimmed)) ||
                (subjectAnalysis.subjectCodes.isNotEmpty() && roomSchedulePhraseRegex.containsMatchIn(trimmed)))

        val hasExplicitSubjectSwap = Regex(
            """\b(?:replaced|substituted)\s+(?:with|by)\b|\binstead\s+of\b|\bin\s+place\s+of\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(trimmed)
        val isClassReplacement = !isAsUsualOnly && !isMissedTest && !isTeacherMeetAlert && !hallSessionDetected && !isExtension && !isPromoOrExternalEvent && assignmentScore < 3 && (
            hasSeparateAddedOrMovedClause ||
                lunchMoveToNextHourRegex.containsMatchIn(trimmed) ||
                moveToNextHourRegex.containsMatchIn(trimmed) ||
                hasSelfLearningHallVenue ||
                hasLabTheorySwap ||
                hasTakenBySwap ||
                hasIsNowSubjectSwap ||
                (hasExplicitSubjectSwap && !hasCancellationWords) ||
                (cancelScore <= 0 && (
                    hasReplacementMove ||
                        (hasExplicitReplacement && !hasCancellationWords) ||
                        hasAdvisoryActivation ||
                        hasRoomScheduleCue ||
                        (!hasCancellationWords && subjectAnalysis.subjectCodes.isNotEmpty() &&
                            (hasPeriodNumber || hasTimeRange || atClockNotTillRegex.containsMatchIn(trimmed) ||
                                (subjectAnalysis.subjectCodes.size >= 2 && singleTillWithHandoffRegex.containsMatchIn(trimmed))))
                    ))
            )

        val isTestExam = testExamStrongRegex.containsMatchIn(trimmed) &&
            !isMissedTest &&
            !isPromoOrExternalEvent &&
            !isTeacherMeetAlert &&
            !hallSessionDetected &&
            !hasReplacementMove &&
            !isExtension &&
            !Regex("""\bcancel(l)?ed\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) &&
            !assignmentDominantForTestRegex.containsMatchIn(trimmed)

        val category = when {
            isMissedTest -> MessageCategory.MISSED_TEST
            isTeacherMeetAlert -> MessageCategory.TEACHER_ALERT
            hallSessionDetected -> MessageCategory.CLASS_CANCELLED
            isTestExam -> MessageCategory.TEST_EXAM
            isClassReplacement -> MessageCategory.CLASS_REPLACED
            willBeFreeRegex.containsMatchIn(trimmed) && !hasCancellationWords -> MessageCategory.CLASS_CANCELLED
            isBringOnlyMessage && (noLaptopNoLab || cancelScore < 3) -> MessageCategory.BRING_ITEM
            cancelScore < 3 && assignmentScore < 3 -> MessageCategory.OTHER
            cancelScore >= assignmentScore && cancelScore >= 3 -> MessageCategory.CLASS_CANCELLED
            assignmentScore >= 3 -> MessageCategory.ASSIGNMENT
            else -> MessageCategory.OTHER
        }

        val parsedDue = if (category == MessageCategory.ASSIGNMENT ||
            category == MessageCategory.TEST_EXAM ||
            category == MessageCategory.MISSED_TEST
        ) {
            parsedDuePreview
        } else {
            null
        }

        return ClassificationResult(
            category = category,
            cancellationScore = cancelScore,
            assignmentScore = assignmentScore,
            isReminder = isReminder && category == MessageCategory.ASSIGNMENT,
            isExtension = isExtension && category == MessageCategory.ASSIGNMENT,
            dueDateText = parsedDue?.displayText,
            dueAtMillis = parsedDue?.dueAtMillis
        )
    }

    companion object {
        private val specificAssignmentDetailRegex = Regex(
            """\b(?:assignment|labsheet|lab\s*sheet|lab\s*report|submit|submission|upload|deadline|due|page|pg|chapter|ch|exercise|ex|module|mod|question|q\.?\s*\d+|problem|\d+)\b""",
            RegexOption.IGNORE_CASE
        )
        private val bareHomeworkPhraseRegex = Regex(
            """\b(?:do|complete|finish|solve)\s+(?:your\s+|the\s+)?(?:homework|hw)\b""",
            RegexOption.IGNORE_CASE
        )

        /**
         * Returns true when a message/clause only mentions bare "do homework"
         * with zero specification (no number, labsheet, deadline, submit/upload, etc.).
         */
        fun isOnlyBareHomework(text: String): Boolean {
            if (!bareHomeworkPhraseRegex.containsMatchIn(text)) return false
            val withoutHw = text.replace(bareHomeworkPhraseRegex, " ")
            return !specificAssignmentDetailRegex.containsMatchIn(withoutHw)
        }
    }
}
