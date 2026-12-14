package com.sergey.powerwidget

import android.content.Context
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Подсказка улицы из офлайн-справочника Жёлтых Вод с указанием причины подбора
 * (старое/русское название или автоисправление опечатки).
 */
data class StreetSuggestion(
    val officialName: String,
    val matchedAlias: String? = null,
    val isCorrection: Boolean = false
)

/**
 * Локальное хранилище, офлайн-подсказки улиц Жёлтых Вод (RU/UK + переименования + Левенштейн)
 * и сопоставление пользовательских адресов с ремонтными работами ЦЕК.
 */
object AddressMatcher {
    private const val KEY_USER_REPAIR_ADDRESSES = "user_repair_addresses"
    private const val MAX_ADDRESSES = 10

    private val STOP_WORDS = setOf(
        "вул", "вулиця", "ул", "улица",
        "бул", "бульвар",
        "пров", "провулок", "пер", "переулок",
        "просп", "проспект", "пр",
        "пл", "площа", "площадь", "майдан",
        "буд", "дом", "д",
        "м", "г", "жовти", "води"
    )

    private data class StreetEntry(
        val officialName: String,
        val aliases: List<String>,
        val normOfficial: String,
        val officialWords: List<String>,
        val officialStems: List<String>,
        val aliasItems: List<Triple<String, List<String>, List<String>>> // (rawAlias, words, stems)
    )

    @Volatile
    private var cachedCatalog: List<StreetEntry>? = null

    fun getRawAddresses(context: Context): String {
        return context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_REPAIR_ADDRESSES, "")
            .orEmpty()
    }

    fun getAddresses(context: Context): List<String> {
        return getRawAddresses(context)
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_ADDRESSES)
    }

    fun saveAddressesList(context: Context, items: List<String>) {
        val cleaned = items
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_ADDRESSES)
            .joinToString("\n")
        context.getSharedPreferences(PowerWidgetProvider.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_REPAIR_ADDRESSES, cleaned)
            .apply()
    }

    /** Приводит русскую и украинскую кириллицу к единой сопоставимой форме. */
    fun normalizeCyrillic(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase(Locale.ROOT)) {
            when (ch) {
                'і', 'ї', 'ы' -> sb.append('и')
                'є', 'э', 'ё' -> sb.append('е')
                'ґ' -> sb.append('г')
                'ь', 'ъ', '\'', '’' -> Unit
                '.', ',', ':', '!', '?', '"', '«', '»' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** Мягкое усечение падежных окончаний для совпадения RU и UK форм. */
    private fun stemToken(token: String): String {
        val t = token.trim()
        if (t.length >= 6) {
            val suffixes6 = listOf("ського", "ского", "ської", "ской")
            for (s in suffixes6) {
                if (t.endsWith(s) && t.length - s.length >= 3) {
                    return t.dropLast(s.length) + "ск"
                }
            }
            val suffixes = listOf("ого", "ему", "ою", "ои", "ая", "яя", "ий", "ей", "ом", "ем")
            for (s in suffixes) {
                if (t.endsWith(s) && t.length - s.length >= 3) {
                    return t.dropLast(s.length)
                }
            }
        }
        if (t.length >= 5 && t.last() in charArrayOf('а', 'я', 'и', 'е', 'у', 'о')) {
            return t.dropLast(1)
        }
        return t
    }

    private fun significantWords(input: String): List<String> {
        return normalizeCyrillic(input)
            .split(Regex("[\\s/;()-]+"))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in STOP_WORDS }
    }

    private fun parseUserAddress(line: String): Pair<List<String>, String?> {
        val norm = normalizeCyrillic(line)
        val rawTokens = norm.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        var houseNumber: String? = null
        val streetTokens = mutableListOf<String>()

        for (tok in rawTokens.asReversed()) {
            if (houseNumber == null && tok.any { it.isDigit() } && tok.length <= 6) {
                houseNumber = tok
            } else if (tok !in STOP_WORDS && tok.length >= 2) {
                streetTokens.add(0, tok)
            }
        }
        return streetTokens to houseNumber
    }

    private fun buildEntry(officialName: String, aliases: List<String> = emptyList()): StreetEntry {
        val offWords = significantWords(officialName)
        val aliasItems = aliases.mapNotNull { al ->
            val words = significantWords(al)
            if (words.isEmpty()) null else Triple(al, words, words.map { stemToken(it) })
        }
        return StreetEntry(
            officialName = officialName,
            aliases = aliases,
            normOfficial = offWords.joinToString(" "),
            officialWords = offWords,
            officialStems = offWords.map { stemToken(it) },
            aliasItems = aliasItems
        )
    }

    private fun loadStreetCatalog(context: Context): List<StreetEntry> {
        cachedCatalog?.let { return it }
        val list = mutableListOf<StreetEntry>()
        try {
            context.resources.openRawResource(R.raw.zhovti_vody_streets).bufferedReader(Charsets.UTF_8).use { reader ->
                reader.forEachLine { rawLine ->
                    val line = rawLine.trim()
                    if (line.isEmpty()) return@forEachLine
                    val parts = line.split("|", limit = 2)
                    val official = parts[0].trim()
                    if (official.isEmpty()) return@forEachLine
                    val aliases = if (parts.size > 1) {
                        parts[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    } else {
                        emptyList()
                    }
                    list.add(buildEntry(official, aliases))
                }
            }
        } catch (_: Exception) {
        }
        cachedCatalog = list
        return list
    }

    private fun buildCatalogWithRepairs(context: Context, repairs: List<RepairOutageItem>): List<StreetEntry> {
        val base = loadStreetCatalog(context)
        if (repairs.isEmpty()) return base

        val knownNorms = base.map { it.normOfficial }.toHashSet()
        val extra = mutableListOf<StreetEntry>()
        val streetExtractRegex = Regex(
            "^((?:вул\\.?|вулиця|бул\\.?|бульвар|пров\\.?|провулок|просп\\.?|проспект|пл\\.?|площа|майдан)\\s+[А-ЯІЇЄҐа-яіїєґ'’\\-.\\s]+?)(?=\\s+\\d|\\s*[,:;]|$)",
            RegexOption.IGNORE_CASE
        )

        for (rep in repairs) {
            for (part in rep.addresses.split(";")) {
                val stripped = part.replace(Regex("^.*?жовті\\s+води\\s*[:,-]*\\s*", RegexOption.IGNORE_CASE), "").trim()
                val m = streetExtractRegex.find(stripped) ?: continue
                var st = m.groupValues[1].replace(Regex("\\s+"), " ").trim(' ', ',', '.', ':', ';')
                st = st.replace(Regex("^вул\\.?\\s+", RegexOption.IGNORE_CASE), "вулиця ")
                    .replace(Regex("^бул\\.?\\s+", RegexOption.IGNORE_CASE), "бульвар ")
                    .replace(Regex("^пров\\.?\\s+", RegexOption.IGNORE_CASE), "провулок ")
                    .replace(Regex("^просп\\.?\\s+", RegexOption.IGNORE_CASE), "проспект ")
                val normKey = significantWords(st).joinToString(" ")
                if (normKey.isNotEmpty() && normKey !in knownNorms) {
                    knownNorms.add(normKey)
                    extra.add(buildEntry(st))
                }
            }
        }
        return if (extra.isEmpty()) base else base + extra
    }

    /** Расстояние Левенштейна для исправления опечаток в названии улицы. */
    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }

    private fun scoreWordList(qTokens: List<String>, qStems: List<String>, targetWords: List<String>, targetStems: List<String>): Int? {
        if (targetWords.isEmpty()) return null
        var worstRank = 0
        for (i in qTokens.indices) {
            val q = qTokens[i]
            val qStem = qStems[i]
            var bestForToken: Int? = null

            for (j in targetWords.indices) {
                val w = targetWords[j]
                val wStem = targetStems[j]
                val rank = when {
                    w == q || w.startsWith(q) -> 0
                    q.length >= 3 && w.contains(q) -> 1
                    q.length >= 3 && (wStem == qStem || wStem.startsWith(qStem)) -> 2
                    q.length >= 3 && abs(w.length - q.length) <= 2 -> {
                        val maxDist = if (q.length <= 4) 1 else 2
                        val dist = levenshtein(q, w)
                        if (dist <= maxDist) 3 + dist else null
                    }
                    else -> null
                }
                if (rank != null && (bestForToken == null || rank < bestForToken)) {
                    bestForToken = rank
                }
            }
            if (bestForToken == null) return null
            if (bestForToken > worstRank) worstRank = bestForToken
        }
        return worstRank
    }

    /** Подбирает улицы Жёлтых Вод по вводу пользователя (поддержка RU/UK, старых названий и опечаток). */
    fun suggestStreets(
        context: Context,
        rawQuery: String,
        repairs: List<RepairOutageItem> = emptyList(),
        limit: Int = 5
    ): List<StreetSuggestion> {
        val qWords = significantWords(rawQuery)
        if (qWords.isEmpty()) return emptyList()

        val qStems = qWords.map { stemToken(it) }
        val catalog = buildCatalogWithRepairs(context, repairs)

        data class Ranked(val rank: Int, val suggestion: StreetSuggestion)
        val candidates = mutableListOf<Ranked>()

        for (entry in catalog) {
            val offScore = scoreWordList(qWords, qStems, entry.officialWords, entry.officialStems)
            var bestScore = offScore
            var matchedAlias: String? = null
            var isCorrection = (offScore != null && offScore >= 3)

            for ((rawAlias, alWords, alStems) in entry.aliasItems) {
                val alScore = scoreWordList(qWords, qStems, alWords, alStems)
                if (alScore != null && (bestScore == null || alScore < bestScore)) {
                    bestScore = alScore
                    matchedAlias = rawAlias
                    isCorrection = (alScore >= 3)
                }
            }

            if (bestScore != null) {
                candidates.add(
                    Ranked(
                        rank = bestScore * 100 + entry.officialName.length,
                        suggestion = StreetSuggestion(
                            officialName = entry.officialName,
                            matchedAlias = matchedAlias,
                            isCorrection = isCorrection
                        )
                    )
                )
            }
        }

        return candidates
            .sortedBy { it.rank }
            .distinctBy { it.suggestion.officialName }
            .take(limit)
            .map { it.suggestion }
    }

    /**
     * Подтягивает официальное название улицы (или исправляет опечатку), если ввод уверенно распознан.
     * Возвращает пару: (итоговая строка улицы, был ли ввод автоматически исправлен/уточнён).
     */
    fun resolveAndCorrectStreet(
        context: Context,
        rawStreet: String,
        repairs: List<RepairOutageItem> = emptyList()
    ): Pair<String, Boolean> {
        val cleaned = rawStreet.replace(Regex("\\s+"), " ").trim()
        if (cleaned.isEmpty()) return "" to false

        val catalog = buildCatalogWithRepairs(context, repairs)
        val qWords = significantWords(cleaned)
        if (qWords.isEmpty()) return cleaned to false

        val exactOfficial = catalog.firstOrNull { it.officialName.equals(cleaned, ignoreCase = true) }
        if (exactOfficial != null) return exactOfficial.officialName to false

        val best = suggestStreets(context, cleaned, repairs, limit = 1).firstOrNull()
        if (best != null && (qWords.maxOf { it.length } >= 3)) {
            val changed = !best.officialName.equals(cleaned, ignoreCase = true)
            return best.officialName to changed
        }
        return cleaned to false
    }

    /**
     * Добавляет адрес в локальный список с автоисправлением улицы.
     * Возвращает пару: (сохранённая строка адреса, было ли автоисправление улицы).
     */
    fun addAddress(
        context: Context,
        rawStreet: String,
        rawHouse: String,
        repairs: List<RepairOutageItem> = emptyList()
    ): Pair<String, Boolean> {
        val (resolvedStreet, wasCorrected) = resolveAndCorrectStreet(context, rawStreet, repairs)
        if (resolvedStreet.isEmpty()) return "" to false

        val house = rawHouse.replace(Regex("\\s+"), "").trim()
        val fullAddress = if (house.isNotEmpty()) "$resolvedStreet, $house" else resolvedStreet
        val list = getAddresses(context).toMutableList()
        if (list.none { it.equals(fullAddress, ignoreCase = true) }) {
            list.add(fullAddress)
            saveAddressesList(context, list)
        }
        return fullAddress to wasCorrected
    }

    fun removeAddress(context: Context, address: String) {
        val list = getAddresses(context).filterNot { it == address }
        saveAddressesList(context, list)
    }

    /** Точно проверяет, входит ли дом пользователя в список или диапазон домов блока. */
    fun isHouseNumberMatch(houseTarget: String, streetBlock: String): Boolean {
        val targetMatch = Regex("\\d+").find(houseTarget) ?: return false
        val target = targetMatch.value.toIntOrNull() ?: return false

        val singleRegex = Regex(
            "(?<![\\d\\-\\u2010-\\u2015\\u2212])\\b(\\d+)[а-яіїєa-z]?(?![\\d\\-\\u2010-\\u2015\\u2212])",
            RegexOption.IGNORE_CASE
        )
        for (m in singleRegex.findAll(streetBlock)) {
            if (m.groupValues[1].toIntOrNull() == target) {
                return true
            }
        }

        val rangeRegex = Regex(
            "(\\d+)\\s*[\\-\\u2010-\\u2015\\u2212]\\s*(\\d+)(?:\\s*\\(([^)]+)\\))?",
            RegexOption.IGNORE_CASE
        )
        for (rm in rangeRegex.findAll(streetBlock)) {
            var st = rm.groupValues[1].toIntOrNull() ?: continue
            var en = rm.groupValues[2].toIntOrNull() ?: continue
            if (st > en) {
                val tmp = st
                st = en
                en = tmp
            }
            if (target in st..en) {
                val parity = rm.groupValues[3].lowercase(Locale.ROOT)
                when {
                    parity.contains("непарн") -> if (target % 2 == 1) return true
                    parity.contains("парн") -> if (target % 2 == 0) return true
                    else -> return true
                }
            }
        }
        return false
    }

    /**
     * Слово блока совпадает с токеном, если равно ему или является его продолжением на 1–2 буквы
     * (падежные окончания). «ленин» не должно совпадать с «ленинградская».
     */
    internal fun wordPrefixMatches(word: String, prefix: String): Boolean =
        word.startsWith(prefix) && word.length - prefix.length <= 2

    private fun blockMatchesTokens(tokens: List<String>, stems: List<String>, blockWords: List<String>, blockStems: List<String>): Boolean {
        if (tokens.isEmpty()) return false
        return tokens.indices.all { idx ->
            val rawTok = tokens[idx]
            val tokStem = stems[idx]
            blockWords.any { w -> w == rawTok || wordPrefixMatches(w, tokStem) } ||
                blockStems.any { bs -> bs == tokStem || (tokStem.length >= 4 && wordPrefixMatches(bs, tokStem)) }
        }
    }

    /** Возвращает список пользовательских адресов, совпавших со строкой адресов ремонта ЦЕК. */
    fun findMatchingUserAddresses(context: Context, rawRepairAddresses: String): List<String> {
        val userAddresses = getAddresses(context)
        if (userAddresses.isEmpty() || rawRepairAddresses.isBlank()) return emptyList()

        val catalog = loadStreetCatalog(context)
        val blocks = rawRepairAddresses.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        val matched = mutableListOf<String>()

        for (userAddr in userAddresses) {
            val (streetTokens, houseNumber) = parseUserAddress(userAddr)
            if (streetTokens.isEmpty()) continue

            val userStems = streetTokens.map { stemToken(it) }
            val normKey = streetTokens.joinToString(" ")
            val catalogEntry = catalog.firstOrNull {
                it.normOfficial == normKey ||
                    it.aliasItems.any { (_, w, _) -> w.joinToString(" ") == normKey }
            }

            val hit = blocks.any { block ->
                val blockWords = normalizeCyrillic(block)
                    .split(Regex("[\\s/;()-]+"))
                    .filter { it.isNotBlank() }
                val blockStems = blockWords.map { stemToken(it) }

                var streetMatched = blockMatchesTokens(streetTokens, userStems, blockWords, blockStems)
                if (!streetMatched && catalogEntry != null) {
                    streetMatched = blockMatchesTokens(catalogEntry.officialWords, catalogEntry.officialStems, blockWords, blockStems) ||
                        catalogEntry.aliasItems.any { (_, alWords, alStems) ->
                            blockMatchesTokens(alWords, alStems, blockWords, blockStems)
                        }
                }

                if (!streetMatched) return@any false
                if (houseNumber != null) isHouseNumberMatch(houseNumber, block) else true
            }

            if (hit) matched.add(userAddr)
        }
        return matched
    }
}
