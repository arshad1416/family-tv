package app.familytv.ui

import app.familytv.data.CategoryEntity
import app.familytv.data.ChannelEntity
import app.familytv.data.Names

/** How long the Sports tab waits before sorting again when nothing in the guide ends sooner. */
internal const val RESORT_MS = 15 * 60_000L

/**
 * The sports in Categories > Sports, in the order their tiles show. A live channel goes under the
 * first sport its own name names, else the one its category names; [More] holds the rest of the
 * general sports categories. Matching tries the more specific sports first ([MATCH_ORDER]), so
 * "NFL" isn't soccer's "football" and horse racing isn't motorsport.
 */
enum class Sport(val label: String, pattern: String?) {
    Hockey("Hockey", """\b(NHL|HOCKEY|WHL|OHL|AHL|QMJHL|LHJMQ|KHL|SHL|HNIC|STANLEY CUP)\b"""),
    AmericanFootball("Football (NFL & CFL)", """\b(NFL|CFL|NCAAF|XFL|UFL|AMERICAN FOOTBALL|COLLEGE FOOTBALL|NIGHT FOOTBALL|RED ?ZONE|SUPER BOWL|GREY CUP)\b"""),
    Soccer(
        "Soccer",
        """⚽|\b(SOCCER|FOOTBALL|F[UÚ]TBOL|FUTEBOL|FU(SS|ẞ|ß)BALL|CALCIO|EPL|PREMIER LEAGUE|LA ?LIGA|LIGA|LIGUE ?1|SERIE [ABC]|BUNDESLIGA|MLS|UEFA|FIFA|""" +
            """CHAMPIONS|EUROPA LEAGUE|CONFERENCE LEAGUE|FA CUP|FA PLAYER|EFL|CARABAO|SPFL|SCOTTISH|EREDIVISIE|RFEF|COPA|COPPA|LEAGUE ONE|LEAGUE TWO|""" +
            """NATIONAL LEAGUE|CHAMPIONSHIP|NIFL|LOI|CONCACAF|CONMEBOL|LIBERTADORES|S[UÜ]PER ?LIG|ROSHN|PRIMEIRA|MATCH OF THE DAY|CYMRU|FFF|DFB)\b""",
    ),
    Basketball("Basketball", """\b(NBA|WNBA|NCAAB|BASKETBALL|BALONCESTO|BASKET|EUROLEAGUE|ACB|LNP|FIBA|MARCH MADNESS)\b"""),
    Baseball("Baseball", """\b(MLB|MILB|BASEBALL|BLUE JAYS|WORLD SERIES)\b"""),
    Cricket("Cricket", """\b(CRICKET|IPL|WILLOW|T20|ASHES)\b"""),
    Tennis("Tennis", """\b(TENNIS|ATP|WTA|WIMBLEDON|ROLAND GARROS)\b"""),
    Golf("Golf", """\b(GOLF|PGA|LPGA|THE MASTERS|RYDER CUP)\b"""),
    Motorsport(
        "Motorsport",
        """\b(F1|FORMULA (1|ONE|2)|MOTO ?GP|NASCAR|INDY ?CAR|RALLY|WRC|SUPERCROSS|MOTOCROSS|MXGP|TT RACES|RACING|DIRTVISION|DTM|WEC|LE MANS)\b""",
    ),
    Combat("Fighting (UFC, boxing, wrestling)", """\b(UFC|MMA|BOXING|BOXEO|BOXE|WWE|AEW|WRESTLING|MATCHROOM|TRILLER|PFL|BELLATOR|TOP RANK|FIGHT\w*|ONE CHAMPIONSHIP)\b"""),
    Rugby("Rugby", """RUGBY|\b(NRL|SUPER LEAGUE|SIX NATIONS|URC)\b"""),
    AussieRules("Aussie rules", """\b(AFL|AUSSIE RULES)\b"""),
    Gaelic("Gaelic games", """\b(GAA\w*|HURLING|GAELIC)\b"""),
    Darts("Darts & snooker", """\b(DARTS|PDC|SNOOKER|POOL)\b"""),
    HorseRacing("Horse racing", """\b(HORSE RACING|RIKSTOTO|RACING TV|TVG|SKY RACING|AT THE RACES)\b"""),
    Cycling("Cycling", """\b(CYCLING|CICLISMO|TOUR DE FRANCE|GCN)\b"""),
    Volleyball("Volleyball", """\bVOLLEY"""),
    More("More sports", null),
    /** Studio, talk and highlights programmes on sports channels, by what they show now ([SportNow]). */
    Shows("Shows & Highlights", null),
    ;

    internal val regex = pattern?.let { Regex(it, RegexOption.IGNORE_CASE) }

    companion object {
        /** Most specific first: each line names what it must win over. */
        private val MATCH_ORDER = listOf(
            HorseRacing, // before motorsport's RACING
            Combat, // ONE CHAMPIONSHIP before soccer
            Darts, Gaelic, Rugby, AussieRules, // GAA football, Super League before soccer
            AmericanFootball, // NFL before soccer's FOOTBALL
            Hockey, Basketball, Baseball, Cricket, Tennis, Golf, Cycling, Volleyball, Motorsport,
            Soccer, // LIGA, CHAMPIONS and FOOTBALL last
        )

        private val GENERAL = Regex("""SPORT|DEPORTE|DESPORTO|\bSPOR\b|\bTSN|\bESPN""", RegexOption.IGNORE_CASE)
        private val PPV = Regex("""\bPPV\b""", RegexOption.IGNORE_CASE)
        /** 24/7 lists loop films and shows, whatever their names say. */
        private val LOOPS = Regex("""\b24/7\b|24-7""")

        fun match(text: String): Sport? = MATCH_ORDER.firstOrNull { it.regex!!.containsMatchIn(text) }

        /** The sport of a channel named [channel] in a category named [category], or null when it isn't sport. */
        fun of(channel: String, category: String): Sport? =
            match(channel) ?: match(category) ?: More.takeIf { GENERAL.containsMatchIn(category) }

        /** Categories whose channels can hold sport: general sports ones, ones naming a sport, and PPV event lists. */
        fun isSportsCategory(name: String): Boolean =
            !LOOPS.containsMatchIn(name) && (GENERAL.containsMatchIn(name) || match(name) != null || PPV.containsMatchIn(name))
    }
}

/**
 * [channels] (from [categories], in the order the person sees them) grouped by sport, in [Sport]'s
 * order, keeping that category order then each category's own channel order within a sport.
 */
fun groupBySport(categories: List<CategoryEntity>, channels: List<ChannelEntity>): Map<Sport, List<ChannelEntity>> =
    groupBySportNow(categories, channels) { ch, category -> Sport.of(ch.name, category)?.let { SportSpot(it) } }.bySport

/**
 * The Sports tab's channels by sport, the Live or Replay tag of each tagged one ("sourceId/streamId"),
 * and [until], the stop of the soonest-ending on-air programme after now (sorts again then).
 */
data class SportGroups(val bySport: Map<Sport, List<ChannelEntity>>, val tags: Map<String, AirTag>, val until: Long? = null)

/** How long to wait before sorting again: just after [until], but never sooner than a minute or later than [RESORT_MS]. */
internal fun resortDelay(until: Long?, now: Long): Long = until?.let { (it - now + 5_000).coerceIn(60_000, RESORT_MS) } ?: RESORT_MS

/** The big sports networks, in the order their channels lead a sport's list (as [networksFirst] does by country). */
private val SPORT_NETWORKS: List<Regex> = listOf(
    "ESPN",
    "TSN",
    "(?:ROGERS )?(?:SPORTSNET|SN(?=\\d|\\s|$))",
    "CBS ?SPORTS|CBSSN",
    "NBC ?SPORTS|NBCSN",
    "FOX ?SPORTS|FS\\d",
    "TNT\\b",
    "BEIN\\b",
).map { Regex("""^\W*(?:$it)""", RegexOption.IGNORE_CASE) }

/** PPV and event channels go after everything else, however they are named. */
private val EVENT_OR_PPV = Regex("""\b(PPV|EVENTS?)\b""", RegexOption.IGNORE_CASE)

/** Rank of a channel that is not a big network and not an event: keeps its place in the list. */
private const val REST = 100

/** [channels] with the big networks first, each network's channels together in name order, the rest in place, events last. */
private fun networksThenEvents(channels: List<ChannelEntity>, names: Map<Pair<String, String>, String>): List<ChannelEntity> {
    val byName = Comparator<ChannelEntity> { a, b -> String.CASE_INSENSITIVE_ORDER.compare(Names.channel(a.name), Names.channel(b.name)) }
    fun rank(c: ChannelEntity): Int {
        val name = Names.channel(c.name)
        if (EVENT_OR_PPV.containsMatchIn(name) || EVENT_OR_PPV.containsMatchIn(names[c.sourceId to c.categoryId].orEmpty())) return Int.MAX_VALUE
        val i = SPORT_NETWORKS.indexOfFirst { it.containsMatchIn(name) }
        return if (i >= 0) i else REST
    }
    return channels.sortedWith { a, b ->
        val ra = rank(a)
        val rb = rank(b)
        when {
            ra != rb -> ra.compareTo(rb)
            ra == Int.MAX_VALUE || ra == REST -> 0
            else -> byName.compare(a, b)
        }
    }
}

/** Like [groupBySport], with [spot] deciding each channel's sport and tag (null leaves it out). */
fun groupBySportNow(
    categories: List<CategoryEntity>,
    channels: List<ChannelEntity>,
    spot: (ChannelEntity, String) -> SportSpot?,
): SportGroups {
    val rank = categories.withIndex().associate { (i, c) -> (c.sourceId to c.categoryId) to i }
    val names = categories.associate { (it.sourceId to it.categoryId) to it.name }
    val out = sortedMapOf<Sport, MutableList<ChannelEntity>>()
    val tags = HashMap<String, AirTag>()
    channels
        .sortedWith(compareBy({ rank[it.sourceId to it.categoryId] ?: Int.MAX_VALUE }, { it.num }, { it.name }))
        .forEach { ch ->
            val s = spot(ch, names[ch.sourceId to ch.categoryId] ?: return@forEach) ?: return@forEach
            out.getOrPut(s.sport) { mutableListOf() }.add(ch)
            s.tag?.let { tags["${ch.sourceId}/${ch.streamId}"] = it }
        }
    return SportGroups(out.mapValues { (_, list) -> networksThenEvents(list, names) }, tags)
}
