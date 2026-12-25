package com.example.stalkerpda

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

internal fun MainActivity.buildProfileAndWalletPage(): LinearLayout {
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }
    val sc = ScrollView(this)
    profileBodyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sc.addView(profileBodyBox)
    root.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    return root
}

internal fun MainActivity.refreshProfileTab() {
    val z = zone ?: return
    val n = nostr ?: return
    profileBodyBox.removeAllViews()

    val cardProfile = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", "#3C4844", 6)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    cardProfile.addView(TextView(this).apply {
        text = "👤 ДОСЬЕ СТАЛКЕРА • Ранг: ${z.myRankTitle()} (${z.myRankPoints} XP)"
        setTextColor(Color.parseColor("#CFAF70"))
        textSize = 12f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
    })

    val etCall = EditText(this).apply {
        setText(z.myCallsign)
        hint = "Позывной"
        setTextColor(Color.parseColor("#DCE3DF"))
        typeface = Typeface.MONOSPACE
    }
    val spFac = Spinner(this).apply {
        adapter = ArrayAdapter(this@refreshProfileTab, android.R.layout.simple_spinner_dropdown_item, Faction.entries.map { it.title })
        setSelection(z.myFactionId)
    }
    val spStat = Spinner(this).apply {
        adapter = ArrayAdapter(this@refreshProfileTab, android.R.layout.simple_spinner_dropdown_item, StalkerStatus.entries.map { it.label })
        setSelection(z.myStatusId)
    }
    val btnSave = Button(this).apply {
        text = "СОХРАНИТЬ ДОСЬЕ"
        textSize = 11f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413"))
        background = pdaBox("#7FB069", "#7FB069", 4)
        setOnClickListener {
            z.saveProfile(etCall.text.toString(), spFac.selectedItemPosition, spStat.selectedItemPosition)
            Toast.makeText(this@refreshProfileTab, "Профиль обновлён", Toast.LENGTH_SHORT).show()
        }
    }
    cardProfile.addView(etCall)
    cardProfile.addView(spFac)
    cardProfile.addView(spStat)
    cardProfile.addView(btnSave, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)).apply { topMargin = dp(6) })
    profileBodyBox.addView(cardProfile, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

    val cardWallet = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", "#CFAF70", 6)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    cardWallet.addView(TextView(this).apply {
        text = "💰 КОШЕЛЁК: ${z.pocketBalanceRu} RU  |  ЯЧЕЙКА В БАРЕ: ${z.stashBalanceRu} RU"
        setTextColor(Color.parseColor("#CFAF70"))
        textSize = 12f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
    })

    val stashRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
    stashRow.addView(Button(this).apply {
        text = "📥 В ЯЧЕЙКУ (200)"
        textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413"))
        background = pdaBox("#CFAF70", "#CFAF70", 4)
        setOnClickListener {
            if (!z.isInsideBaseOrShelter(false)) {
                Toast.makeText(this@refreshProfileTab, "Ячейка доступна только в радиусе Базы!", Toast.LENGTH_SHORT).show()
            } else if (!z.moveMoneyToStash(200)) {
                Toast.makeText(this@refreshProfileTab, "Недостаточно RU", Toast.LENGTH_SHORT).show()
            }
        }
    }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(4) })

    stashRow.addView(Button(this).apply {
        text = "📤 СНЯТЬ (200)"
        textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#252E2B", "#3C4844", 4)
        setOnClickListener {
            if (!z.isInsideBaseOrShelter(false)) {
                Toast.makeText(this@refreshProfileTab, "Ячейка доступна только в радиусе Базы!", Toast.LENGTH_SHORT).show()
            } else if (!z.takeMoneyFromStash(200)) {
                Toast.makeText(this@refreshProfileTab, "В ячейке пусто", Toast.LENGTH_SHORT).show()
            }
        }
    }, LinearLayout.LayoutParams(0, dp(32), 1f))
    cardWallet.addView(stashRow)

    for (tx in z.walletLog.take(6)) {
        val sign = if (tx.amountRu > 0) "+${tx.amountRu}" else "${tx.amountRu}"
        cardWallet.addView(TextView(this).apply {
            text = "[${tx.timeStr}] $sign RU • ${tx.peerCall} (${tx.reason})"
            setTextColor(Color.parseColor(if (tx.amountRu > 0) "#7FB069" else "#E57373"))
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(3), 0, 0)
        })
    }
    profileBodyBox.addView(cardWallet, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
    val cardKeys = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", "#3C4844", 6)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    cardKeys.addView(TextView(this).apply {
        text = "🔑 ИДЕНТИФИКАТОР КПК (PUBKEY):\n${n.pubKeyHex}"
        setTextColor(Color.parseColor("#86948E"))
        textSize = 10f
        typeface = Typeface.MONOSPACE
    })
    val keyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
    keyRow.addView(Button(this).apply {
        text = "📋 КОПИРОВАТЬ ID"
        textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#252E2B", "#3C4844", 4)
        setOnClickListener {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("PUBKEY", n.pubKeyHex))
            Toast.makeText(this@refreshProfileTab, "PubKey скопирован", Toast.LENGTH_SHORT).show()
        }
    }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(4) })

    keyRow.addView(Button(this).apply {
        text = "🔐 ИМПОРТ КЛЮЧА"
        textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413"))
        background = pdaBox("#CFAF70", "#CFAF70", 4)
        setOnClickListener {
            val inp = EditText(this@refreshProfileTab).apply { hint = "64 hex символа приватного ключа" }
            AlertDialog.Builder(this@refreshProfileTab)
                .setTitle("Импорт ключа КПК / Админа")
                .setView(inp)
                .setPositiveButton("Применить") { _, _ ->
                    if (n.applyPrivateKeyHex(inp.text.toString())) {
                        Toast.makeText(this@refreshProfileTab, "Ключ применён!", Toast.LENGTH_SHORT).show()
                        refreshAllPdaUi()
                    } else {
                        Toast.makeText(this@refreshProfileTab, "Неверный формат ключа", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
    }, LinearLayout.LayoutParams(0, dp(32), 1f))
    cardKeys.addView(keyRow)
    profileBodyBox.addView(cardKeys)
}

internal fun MainActivity.buildAdminPage(): LinearLayout {
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }
    val sc = ScrollView(this)
    adminBodyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sc.addView(adminBodyBox)
    root.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    return root
}

internal fun MainActivity.refreshAdminTab() {
    val z = zone ?: return
    val n = nostr ?: return
    adminBodyBox.removeAllViews()
    if (!n.isLocalUserAdmin()) return

    adminBodyBox.addView(TextView(this).apply {
        text = "☢ ТЕРМИНАЛ УПРАВЛЕНИЯ ЗОНОЙ (АДМИН)"
        setTextColor(Color.parseColor("#E53935"))
        textSize = 13f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, 0, 0, dp(8))
    })

    val emRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    emRow.addView(Button(this).apply {
        text = "⚠️ ТРЕВОГА ВЫБРОСА"
        textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.BLACK)
        background = pdaBox("#FFA726", "#FFA726", 4)
        setOnClickListener { z.adminTriggerEmission(EmissionPhase.WARNING, 60) }
    }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(4) })

    emRow.addView(Button(this).apply {
        text = "☢ СТАРТ ВЫБРОСА"
        textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.WHITE)
        background = pdaBox("#B71C1C", "#EF5350", 4)
        setOnClickListener { z.adminTriggerEmission(EmissionPhase.ACTIVE, 90) }
    }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(4) })

    emRow.addView(Button(this).apply {
        text = "✅ СТОП"
        textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.BLACK)
        background = pdaBox("#7FB069", "#7FB069", 4)
        setOnClickListener { z.adminTriggerEmission(EmissionPhase.ENDED, 15) }
    }, LinearLayout.LayoutParams(0, dp(36), 0.7f))
    adminBodyBox.addView(emRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

    adminBodyBox.addView(Button(this).apply {
        text = "📢 ОПУБЛИКОВАТЬ НОВОСТЬ / СОБЫТИЕ"
        textSize = 11f
        setTextColor(Color.parseColor("#101413"))
        background = pdaBox("#CFAF70", "#CFAF70", 4)
        setOnClickListener {
            val box = LinearLayout(this@refreshAdminTab).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
            val etT = EditText(this@refreshAdminTab).apply { hint = "Заголовок события" }
            val etB = EditText(this@refreshAdminTab).apply { hint = "Текст сводки" }
            box.addView(etT); box.addView(etB)
            AlertDialog.Builder(this@refreshAdminTab).setTitle("Новость от Штаба").setView(box)
                .setPositiveButton("В эфир") { _, _ -> z.adminPublishNews(etT.text.toString(), etB.text.toString()) }
                .setNegativeButton("Отмена", null).show()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(6) })

    adminBodyBox.addView(Button(this).apply {
        text = "💰 ВЫДАТЬ / СПИСАТЬ RU СТАЛКЕРУ"
        textSize = 11f
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#252E2B", "#3C4844", 4)
        setOnClickListener {
            val peers = listOf(StalkerContact(n.pubKeyHex, "${z.myCallsign} (Я)")) + z.contacts.values.toList()
            val names = peers.map { "${it.callsign} (${it.pubHex.take(8)}...)" }.toTypedArray()
            AlertDialog.Builder(this@refreshAdminTab).setTitle("Выберите получателя").setItems(names) { _, which ->
                val target = peers[which]
                val inp = EditText(this@refreshAdminTab).apply { hint = "Сумма RU"; inputType = InputType.TYPE_CLASS_NUMBER }
                AlertDialog.Builder(this@refreshAdminTab).setTitle("Начислить для ${target.callsign}").setView(inp)
                    .setPositiveButton("Выдать") { _, _ ->
                        val amt = inp.text.toString().toIntOrNull() ?: 0
                        if (amt > 0) z.adminGrantMoney(target.pubHex, target.callsign, amt, "Выплата от Штаба")
                    }.show()
            }.show()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply { bottomMargin = dp(6) })

    adminBodyBox.addView(Button(this).apply {
        text = "📖 ДОБАВИТЬ СТАТЬЮ В ВИКИ ЗОНЫ"
        textSize = 11f
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#252E2B", "#3C4844", 4)
        setOnClickListener {
            val box = LinearLayout(this@refreshAdminTab).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
            val etCat = EditText(this@refreshAdminTab).apply { hint = "Категория (Мутанты / Аномалии / Артефакты)" }
            val etTit = EditText(this@refreshAdminTab).apply { hint = "Название" }
            val etDng = EditText(this@refreshAdminTab).apply { hint = "Класс опасности" }
            val etSum = EditText(this@refreshAdminTab).apply { hint = "Кратко" }
            val etDet = EditText(this@refreshAdminTab).apply { hint = "Полное описание" }
            box.addView(etCat); box.addView(etTit); box.addView(etDng); box.addView(etSum); box.addView(etDet)
            AlertDialog.Builder(this@refreshAdminTab).setTitle("Новая запись Энциклопедии").setView(box)
                .setPositiveButton("Опубликовать") { _, _ ->
                    z.adminPublishWiki(etCat.text.toString(), etTit.text.toString(), etDng.text.toString(), etSum.text.toString(), etDet.text.toString())
                }.setNegativeButton("Отмена", null).show()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)))
}
