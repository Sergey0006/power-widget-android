package com.sergey.powerwidget

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * Локальное хранилище и умное RU/UK сопоставление пользовательских адресов
 * для выделения релевантных ремонтных отключений ЦЕК на устройстве.
 */
object AddressMatcher {
    private const val KEY_USER_REPAIR_ADDRESSES = "user_repair_addresses"
    private const val MAX_ADDRESSES = 10

    private val STOP_WORDS = setOf(
        "вул", "вулиця", "ул", "улица",
        "бул", "бульвар",
        "пров", "провулок", "пер", "переулок",
        "просп", "проспект", "пр",
        "буд", "дом", "д",
        "м", "г", "жовти", "води"
    )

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

    fun saveAddresses(context: Context, rawText: String) {
        val cleaned = rawText
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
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

    /** Мягкое усечение падежных и родовых окончаний для совпадения RU и UK форм фамилий/улиц. */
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

    private fun parseUserAddress(line: String): Pair<List<String>, String?> {
        val norm = normalizeCyrillic(line)
        val rawTokens = norm.split(Regex("\\s+")).filter { it.isNotBlank() }
        var houseNumber: String? = null
        val streetTokens = mutableListOf<String>()

        for (tok in rawTokens.asReversed()) {
            if (houseNumber == null && tok.any { it.isDigit() }) {
                houseNumber = tok
            } else if (tok !in STOP_WORDS && tok.length >= 3) {
                streetTokens.add(0, tok)
            }
        }
        return streetTokens to houseNumber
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

    /** Возвращает список пользовательских адресов, совпавших со строкой адресов ремонта ЦЕК. */
    fun findMatchingUserAddresses(context: Context, rawRepairAddresses: String): List<String> {
        val userAddresses = getAddresses(context)
        if (userAddresses.isEmpty() || rawRepairAddresses.isBlank()) return emptyList()

        val blocks = rawRepairAddresses.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        val matched = mutableListOf<String>()

        for (userAddr in userAddresses) {
            val (streetTokens, houseNumber) = parseUserAddress(userAddr)
            if (streetTokens.isEmpty()) continue

            val userStems = streetTokens.map { stemToken(it) }
            val hit = blocks.any { block ->
                val blockNormWords = normalizeCyrillic(block)
                    .split(Regex("[\\s/;()-]+"))
                    .filter { it.isNotBlank() }
                val blockStems = blockNormWords.map { stemToken(it) }

                val streetMatched = streetTokens.indices.all { idx ->
                    val rawTok = streetTokens[idx]
                    val tokStem = userStems[idx]
                    blockNormWords.any { w -> w == rawTok || w.startsWith(tokStem) } ||
                        blockStems.any { bs -> bs == tokStem || (tokStem.length >= 4 && bs.startsWith(tokStem)) }
                }

                if (!streetMatched) return@any false
                if (houseNumber != null) isHouseNumberMatch(houseNumber, block) else true
            }

            if (hit) matched.add(userAddr)
        }
        return matched
    }

    /** Показывает единый Aurora-диалог для добавления и редактирования адресов на устройстве. */
    fun showAddressesDialog(activity: Activity, onSaved: () -> Unit) {
        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(R.layout.dialog_user_addresses)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(
                    (activity.resources.displayMetrics.widthPixels * 0.90).toInt(),
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
        }

        val etInput = dialog.findViewById<EditText>(R.id.et_user_addresses)
        val btnClear = dialog.findViewById<MaterialButton>(R.id.btn_clear_addresses)
        val btnSave = dialog.findViewById<MaterialButton>(R.id.btn_save_addresses)

        etInput.setText(getRawAddresses(activity))
        etInput.setSelection(etInput.text.length)

        btnClear.setOnClickListener {
            etInput.setText("")
        }

        btnSave.setOnClickListener {
            saveAddresses(activity, etInput.text.toString())
            Toast.makeText(activity, activity.getString(R.string.toast_addresses_saved), Toast.LENGTH_SHORT).show()
            dialog.dismiss()
            onSaved()
        }

        dialog.show()
    }
}
