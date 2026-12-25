package com.notitia.app.domain.timetable

data class ElectiveOption(
    val id: String,
    val code: String,
    val title: String,
    val shortTitle: String,
    val faculty: String,
    val room: String,
    val activeSlots: Set<Pair<String, Int>>,
    val slangAliases: List<String>
) {
    fun hasSlot(dayKey: String, period: Int): Boolean = (dayKey to period) in activeSlots

    fun slotSummary(): String = activeSlots.joinToString(", ") { (d, p) -> "$d $p" }
}

object ElectiveCatalog {
    val options: List<ElectiveOption> = listOf(
        ElectiveOption(
            id = "23HUM242",
            code = "23HUM242",
            title = "The Message of Bhagavad Gita",
            shortTitle = "Bhagavad Gita",
            faculty = "Bri Ruphiny",
            room = "S102",
            activeSlots = setOf("WED" to 3, "THU" to 4, "THU" to 7),
            slangAliases = listOf("23hum242", "hum242", "bhagavad gita", "gita", "geeta", "bg", "ruphiny")
        ),
        ElectiveOption(
            id = "23SAN230",
            code = "23SAN230",
            title = "Sanskrit I",
            shortTitle = "Sanskrit I",
            faculty = "Dr Midhun P",
            room = "A201B",
            activeSlots = setOf("WED" to 3, "THU" to 4),
            slangAliases = listOf("23san230", "san230", "sanskrit", "sans", "skt", "midhun")
        ),
        ElectiveOption(
            id = "23MAL230",
            code = "23MAL230",
            title = "Malayalam I",
            shortTitle = "Malayalam I",
            faculty = "Mr Raju Madhavan",
            room = "N311B",
            activeSlots = setOf("WED" to 3, "THU" to 7),
            slangAliases = listOf("23mal230", "mal230", "malayalam", "malyalam", "mal", "raju", "madhavan")
        ),
        ElectiveOption(
            id = "23ENG232_S103",
            code = "23ENG232",
            title = "Insights into Life through English Literature",
            shortTitle = "English Lit",
            faculty = "Ms Shilpa S",
            room = "S103",
            activeSlots = setOf("WED" to 3, "THU" to 7),
            slangAliases = listOf(
                "23eng232", "eng232", "english literature", "english lit", "eng lit",
                "literature", "lit", "insights into life", "shilpa"
            )
        ),
        ElectiveOption(
            id = "23ENG232_N311D",
            code = "23ENG232",
            title = "Insights into Life through English Literature",
            shortTitle = "English Lit",
            faculty = "Dr Gopika Raja",
            room = "N311D",
            activeSlots = setOf("WED" to 3, "THU" to 7),
            slangAliases = listOf(
                "23eng232", "eng232", "english literature", "english lit", "eng lit",
                "literature", "lit", "insights into life", "gopika"
            )
        ),
        ElectiveOption(
            id = "24ENG242",
            code = "24ENG242",
            title = "Regional Short Stories in Translation",
            shortTitle = "Short Stories",
            faculty = "Dr Indu B",
            room = "A201A",
            activeSlots = setOf("WED" to 3, "THU" to 4),
            slangAliases = listOf("24eng242", "eng242", "regional short stories", "short stories", "translation", "indu")
        ),
        ElectiveOption(
            id = "23ENG230",
            code = "23ENG230",
            title = "Business Communication",
            shortTitle = "Business Comm",
            faculty = "Dr Aswathy Das",
            room = "S301",
            activeSlots = setOf("WED" to 3, "THU" to 4, "THU" to 7, "WED" to 9),
            slangAliases = listOf("23eng230", "eng230", "business communication", "biz comm", "bcomm", "bcom", "aswathy")
        )
    )

    fun findById(id: String?): ElectiveOption? = options.firstOrNull { it.id == id }
}
