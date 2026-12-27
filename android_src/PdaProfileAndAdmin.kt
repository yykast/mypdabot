package com.example.stalkerpda

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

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
    val etCur = profileBodyBox.findViewWithTag<EditText>("et_callsign")
    val spFacCur = profileBodyBox.findViewWithTag<Spinner>("sp_faction")
    val spStatCur = profileBodyBox.findViewWithTag<Spinner>("sp_status")
    val hasPendingEdits = spFacCur != null && spStatCur != null && (
        spFacCur.selectedItemPosition != z.myFactionId ||
        spStatCur.selectedItemPosition != z.myStatusId ||
        (etCur != null && etCur.text.toString().trim() != z.myCallsign)
    )
    if (profileBodyBox.childCount > 0 && ((profileBodyBox.findFocus() is EditText) || 
        etCur?.isFocused == true ||
        spFacCur?.hasWindowFocus() == false ||
        spStatCur?.hasWindowFocus() == false ||
        hasPendingEdits
    )) {
        return
    }
    profileBodyBox.removeAllViews()

    val fac = Faction.fromId(z.myFactionId)
    val cardGame = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", if (n.hasActiveGame()) "#7FB069" else "#CFAF70", 6)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    if (n.hasActiveGame()) {
        cardGame.addView(TextView(this).apply {
            text = "🎮 АКТИВНАЯ ИГРА: ${n.gameKey}${if (n.isGameAdmin()) " [ОРГАНИЗАТОР]" else ""}"
            setTextColor(Color.parseColor("#7FB069")); textSize = 12f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        })
        val gRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        gRow.addView(Button(this).apply {
            text = "🔗 ССЫЛКА-ПРОПУСК"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#101413")); background = pdaBox("#CFAF70", "#CFAF70", 4)
            setOnClickListener {
                val link = ZoneConfig.TG_MINI_APP_URL + "#key=" + n.gameKey
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("GAME_LINK", link))
                Toast.makeText(this@refreshProfileTab, "Ссылка-пропуск скопирована!", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(0, dp(32), 1f).apply { marginEnd = dp(4) })
        gRow.addView(Button(this).apply {
            text = "🚪 ВЫЙТИ"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#3C4844", 4)
            setPadding(0, 0, 0, 0); setOnClickListener { z.leaveGameCleanup(); Toast.makeText(this@refreshProfileTab, "🚪 Вы вышли из игры", Toast.LENGTH_SHORT).show(); refreshProfileTab(); refreshAllPdaUi() }
        }, LinearLayout.LayoutParams(0, dp(32), 0.8f))
        cardGame.addView(gRow)
        if (n.isGameAdmin()) {
            cardGame.addView(Button(this).apply {
                text = "⏹ СТОП-ИГРА (ДЛЯ ВСЕХ)"; textSize = 10f; minHeight = 0; minimumHeight = 0
                setTextColor(Color.WHITE); background = pdaBox("#B71C1C", "#EF5350", 4)
                setOnClickListener {
                    n.publishPacket(ZonePacket(type = "GAME_STOP", senderCall = z.myCallsign, room = "GAME_MAIN", text = "Стоп-игра"))
                    z.leaveGameCleanup(); Toast.makeText(this@refreshProfileTab, "⏹ Стоп-игра объявлена!", Toast.LENGTH_SHORT).show(); refreshProfileTab(); refreshAllPdaUi()
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32)).apply { topMargin = dp(4) })
        }
    } else {
        cardGame.addView(TextView(this).apply {
            text = "🔒 ТАКТИЧЕСКИЙ КОНТУР (НЕ АКТИВЕН)"
            setTextColor(Color.parseColor("#CFAF70")); textSize = 11.5f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        })
        val etGk = EditText(this).apply {
            hint = "Код допуска игры (напр. КОРДОН)"
            setTextColor(Color.parseColor("#DCE3DF"))
            setHintTextColor(Color.parseColor("#86948E"))
            typeface = Typeface.MONOSPACE
        }
        cardGame.addView(etGk)
        val durLabels = listOf("⏱ Длительность: 6 часов", "⏱ Длительность: 12 часов", "⏱ Длительность: 24 часа", "⏱ Длительность: 48 часов", "♾ Без таймера (до Стоп-игры)")
        val durValues = listOf(21_600_000L, 43_200_000L, 86_400_000L, 172_800_000L, 0L)
        val spDur = Spinner(this).apply {
            adapter = ArrayAdapter(this@refreshProfileTab, android.R.layout.simple_spinner_dropdown_item, durLabels)
            setSelection(1)
        }
        if (n.isLocalUserAdmin()) cardGame.addView(spDur, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)).apply { bottomMargin = dp(6) })
        val gRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        gRow.addView(Button(this).apply {
            text = "🔑 ВОЙТИ"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#101413")); background = pdaBox("#7FB069", "#7FB069", 4)
            setOnClickListener {
                val k = etGk.text.toString().trim().uppercase(Locale.US).take(32)
                if (k.length < 3) { Toast.makeText(this@refreshProfileTab, "Введите код игры (минимум 3 символа)", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                isEnabled = false; text = "⏳ ПРОВЕРКА..."
                n.verifyAndJoinGame(k) { ok, msg ->
                    runOnUiThread {
                        isEnabled = true; text = "🔑 ВОЙТИ"
                        Toast.makeText(this@refreshProfileTab, msg, Toast.LENGTH_SHORT).show()
                        if (ok) { activeChannelCode = "GAME_MAIN"; z.sendPresencePing(); refreshProfileTab(); refreshAllPdaUi() }
                    }
                }
            }
        }, LinearLayout.LayoutParams(0, dp(34), 1f).apply { marginEnd = if (n.isLocalUserAdmin()) dp(4) else 0 })
        if (n.isLocalUserAdmin()) {
            gRow.addView(Button(this).apply {
                text = "👑 СОЗДАТЬ"; textSize = 10f; minHeight = 0; minimumHeight = 0
                setTextColor(Color.parseColor("#101413")); background = pdaBox("#CFAF70", "#CFAF70", 4)
                setOnClickListener {
                    val k = etGk.text.toString().trim().uppercase(Locale.US).take(32).ifEmpty { "ZONE-${(1000..9999).random()}" }
                    val dMs = durValues.getOrElse(spDur.selectedItemPosition) { 0L }
                    val exp = if (dMs > 0L) System.currentTimeMillis() + dMs else 0L
                    z.leaveGameCleanup(); n.enterGame(k, true, exp)
                    n.publishPacket(ZonePacket(type = "GAME_OPEN", senderCall = z.myCallsign, room = "GAME_MAIN", text = "Игра $k открыта", extra = exp.toString()))
                    activeChannelCode = "GAME_MAIN"; z.sendPresencePing(); refreshProfileTab(); refreshAllPdaUi()
                    Toast.makeText(this@refreshProfileTab, "👑 Игра «$k» создана!", Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(0, dp(34), 1f))
        }
        cardGame.addView(gRow)
    }
    profileBodyBox.addView(cardGame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

    val cardProfile = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", "#3C4844", 6)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }

    val topDossier = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val avFile = getAvatarFile()
    if (avFile.exists()) {
        val bmp = BitmapFactory.decodeFile(avFile.absolutePath)
        if (bmp != null) {
            topDossier.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = pdaBox("#121615", fac.colorHex, 4)
                setPadding(dp(2), dp(2), dp(2), dp(2))
                setOnClickListener { showAvatarOptionsDialog() }
            }, LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(10) })
        }
    } else {
        topDossier.addView(TextView(this).apply {
            text = z.myCallsign.take(2).uppercase(Locale.US)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(fac.colorHex)); textSize = 18f
            typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            background = pdaBox("#121615", fac.colorHex, 4)
            setOnClickListener { showAvatarOptionsDialog() }
        }, LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(10) })
    }

    val statCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    statCol.addView(TextView(this).apply {
        text = "👤 ${z.myCallsign} [${fac.title}]"
        setTextColor(Color.parseColor("#CFAF70")); textSize = 12f
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
    })
    statCol.addView(TextView(this).apply {
        text = "Ранг: ${z.myRankTitle()} (${z.myRankPoints} XP)"
        setTextColor(Color.parseColor("#7FB069")); textSize = 10.5f; typeface = Typeface.MONOSPACE
    })
    val walkedKm = String.format(Locale.US, "%.1f км", z.totalWalkedMeters / 1000f)
    statCol.addView(TextView(this).apply {
        text = "Пройдено: $walkedKm • Контрактов: ${z.completedQuestsCount}"
        setTextColor(Color.parseColor("#86948E")); textSize = 10f; typeface = Typeface.MONOSPACE
    })
    topDossier.addView(statCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    cardProfile.addView(topDossier)

    val etCall = EditText(this).apply {
        tag = "et_callsign"
        setText(z.myCallsign); hint = "Позывной"
        setTextColor(Color.parseColor("#DCE3DF")); typeface = Typeface.MONOSPACE
    }
    val spFac = Spinner(this).apply {
        tag = "sp_faction"
        adapter = ArrayAdapter(this@refreshProfileTab, android.R.layout.simple_spinner_dropdown_item, Faction.entries.map { it.title })
        setSelection(z.myFactionId)
    }
    val spStat = Spinner(this).apply {
        tag = "sp_status"
        adapter = ArrayAdapter(this@refreshProfileTab, android.R.layout.simple_spinner_dropdown_item, StalkerStatus.entries.map { it.label })
        setSelection(z.myStatusId)
    }
    val btnSave = Button(this).apply {
        text = "СОХРАНИТЬ ДОСЬЕ"; textSize = 11f; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#7FB069", "#7FB069", 4)
        setPadding(dp(8), dp(7), dp(8), dp(7))
        setOnClickListener {
            z.saveProfile(etCall.text.toString(), spFac.selectedItemPosition, spStat.selectedItemPosition)
            Toast.makeText(this@refreshProfileTab, "Профиль обновлён", Toast.LENGTH_SHORT).show()
        }
    }
    cardProfile.addView(etCall)
    cardProfile.addView(spFac)
    cardProfile.addView(spStat)
    cardProfile.addView(btnSave, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

    val cardWallet = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", "#CFAF70", 6)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    cardWallet.addView(TextView(this).apply {
        text = "💰 КОШЕЛЁК: ${z.pocketBalanceRu} RU  |  ЯЧЕЙКА: ${z.stashBalanceRu} RU"
        setTextColor(Color.parseColor("#CFAF70")); textSize = 11.5f
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
    })

    val stashRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
    stashRow.addView(Button(this).apply {
        text = "📥 В ЯЧЕЙКУ"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#CFAF70", "#CFAF70", 4)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener {
            if (!z.isInsideBaseOrShelter(false)) Toast.makeText(this@refreshProfileTab, "Ячейка доступна только в радиусе Базы!", Toast.LENGTH_SHORT).show()
            else showStashAmountDialog(toStash = true)
        }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })

    stashRow.addView(Button(this).apply {
        text = "📤 СНЯТЬ"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener {
            if (!z.isInsideBaseOrShelter(false)) Toast.makeText(this@refreshProfileTab, "Ячейка доступна только в радиусе Базы!", Toast.LENGTH_SHORT).show()
            else showStashAmountDialog(toStash = false)
        }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    cardWallet.addView(stashRow)
    for (tx in z.walletLog.take(6)) {
        val sign = if (tx.amountRu > 0) "+${tx.amountRu}" else "${tx.amountRu}"
        cardWallet.addView(TextView(this).apply {
            text = "[${tx.timeStr}] $sign RU • ${tx.peerCall} (${tx.reason})"
            setTextColor(Color.parseColor(if (tx.amountRu > 0) "#7FB069" else "#E57373"))
            textSize = 10f; typeface = Typeface.MONOSPACE; setPadding(0, dp(3), 0, 0)
        })
    }
    for (ptx in z.pendingTransfers) {
        val secLeft = (180 - ((System.currentTimeMillis() - ptx.createdAtMs) / 1000)).coerceAtLeast(0)
        val pRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, 0) }
        pRow.addView(TextView(this).apply {
            text = "⏳ ${ptx.amountRu} RU -> ${ptx.targetCall} (${secLeft}с)"
            setTextColor(Color.parseColor("#FFA726")); textSize = 10f; typeface = Typeface.MONOSPACE
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        pRow.addView(Button(this).apply {
            text = "↩ ОТМЕНА"; textSize = 9.5f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.WHITE); background = pdaBox("#C62828", "#EF5350", 4)
            setPadding(dp(6), dp(4), dp(6), dp(4))
            setOnClickListener { z.cancelPendingTransfer(ptx.pkt.id) }
        })
        cardWallet.addView(pRow)
    }

    val cardKeys = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", "#3C4844", 6)
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    cardKeys.addView(TextView(this).apply {
        text = "🔑 ИДЕНТИФИКАТОР КПК (PUBKEY):\n${n.pubKeyHex}"
        setTextColor(Color.parseColor("#86948E")); textSize = 10f; typeface = Typeface.MONOSPACE
    })

    cardKeys.addView(Button(this).apply {
        text = "🔐 ВХОД ПО ПОЗЫВНОМУ И ПАРОЛЮ"; textSize = 10.5f; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#CFAF70", "#CFAF70", 4)
        setPadding(dp(8), dp(7), dp(8), dp(7))
        setOnClickListener {
            val box = LinearLayout(this@refreshProfileTab).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4))
            }
            val etC = EditText(this@refreshProfileTab).apply { setText(z.myCallsign); hint = "Позывной (напр. SHAMAN)" }
            val etP = EditText(this@refreshProfileTab).apply {
                hint = "Секретный пароль (мин. 4 символа)"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            box.addView(etC); box.addView(etP)
            AlertDialog.Builder(this@refreshProfileTab)
                .setTitle("Единый аккаунт (APK + Web)")
                .setMessage("Один и тот же позывной и пароль откроют этот аккаунт на любом телефоне и в браузере.")
                .setView(box)
                .setPositiveButton("Войти") { _, _ ->
                    val call = etC.text.toString().trim().uppercase(Locale.US).take(18)
                    val pass = etP.text.toString().trim()
                    if (call.isEmpty() || pass.length < 4) {
                        Toast.makeText(this@refreshProfileTab, "Укажите позывной и пароль от 4 символов", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                        .digest("STALKER_PDA_ACC:$call:$pass".toByteArray(Charsets.UTF_8))
                    val hex = digest.joinToString("") { String.format(Locale.US, "%02x", it) }
                    if (n.applyPrivateKeyHex(hex)) {
                        z.saveProfile(call, z.myFactionId, z.myStatusId)
                        if (n.isEnabled) { n.disconnect(); n.connect() }
                        refreshAllPdaUi()
                        Toast.makeText(this@refreshProfileTab, "✅ Вход выполнен: $call", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

    val keyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(5), 0, 0) }
    keyRow.addView(Button(this).apply {
        text = "📋 ID"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("PUBKEY", n.pubKeyHex))
            Toast.makeText(this@refreshProfileTab, "Публичный ID скопирован", Toast.LENGTH_SHORT).show()
        }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f).apply { marginEnd = dp(4) })

    keyRow.addView(Button(this).apply {
        text = "🔑 ЭКСПОРТ"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#7FB069", "#7FB069", 4)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener {
            AlertDialog.Builder(this@refreshProfileTab)
                .setTitle("Приватный ключ аккаунта")
                .setMessage("Никому не передавайте этот ключ (только для переноса на свои устройства):\n\n${n.privKeyHex}")
                .setPositiveButton("Скопировать") { _, _ ->
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("PRIVKEY", n.privKeyHex))
                    Toast.makeText(this@refreshProfileTab, "Приватный ключ скопирован!", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Закрыть", null)
                .show()
        }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })

    keyRow.addView(Button(this).apply {
        text = "📥 ИМПОРТ"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#CFAF70", "#CFAF70", 4)
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener {
            val inp = EditText(this@refreshProfileTab).apply { hint = "64 hex символа приватного ключа" }
            AlertDialog.Builder(this@refreshProfileTab).setTitle("Импорт ключа КПК").setView(inp)
                .setPositiveButton("Применить") { _, _ ->
                    if (n.applyPrivateKeyHex(inp.text.toString())) {
                        if (n.isEnabled) { n.disconnect(); n.connect() }
                        Toast.makeText(this@refreshProfileTab, "Ключ применён!", Toast.LENGTH_SHORT).show()
                        refreshAllPdaUi()
                    } else Toast.makeText(this@refreshProfileTab, "Неверный формат ключа", Toast.LENGTH_SHORT).show()
                }.setNegativeButton("Отмена", null).show()
        }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    cardKeys.addView(keyRow)
    if (isLandscapePda) {
        val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(cardProfile) }
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(cardWallet, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
            addView(cardKeys)
        }
        cols.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f).apply { marginEnd = dp(8) })
        cols.addView(rightCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f))
        profileBodyBox.addView(cols)
    } else {
        profileBodyBox.addView(cardProfile, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        profileBodyBox.addView(cardWallet, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        profileBodyBox.addView(cardKeys)
    }
}

private fun MainActivity.showAvatarOptionsDialog() {
    val f = getAvatarFile()
    val items = if (f.exists()) arrayOf("Выбрать фото из галереи", "Удалить фото (вернуть инициалы)") else arrayOf("Выбрать фото из галереи")
    AlertDialog.Builder(this).setTitle("Аватарка КПК").setItems(items) { _, which ->
        if (which == 0) pickAvatarLauncher.launch("image/*")
        else { f.delete(); refreshProfileTab() }
    }.setNegativeButton("Отмена", null).show()
}

private fun MainActivity.showStashAmountDialog(toStash: Boolean) {
    val z = zone ?: return
    val maxRu = if (toStash) z.pocketBalanceRu else z.stashBalanceRu
    val inp = EditText(this).apply { hint = "Сумма RU (доступно: $maxRu)"; inputType = InputType.TYPE_CLASS_NUMBER }
    AlertDialog.Builder(this).setTitle(if (toStash) "📥 Положить в ячейку" else "📤 Снять из ячейки").setView(inp)
        .setPositiveButton("Выполнить") { _, _ ->
            val amt = inp.text.toString().toIntOrNull() ?: 0
            val ok = if (toStash) z.moveMoneyToStash(amt) else z.takeMoneyFromStash(amt)
            if (!ok) Toast.makeText(this, "Некорректная сумма", Toast.LENGTH_SHORT).show()
        }
        .setNeutralButton("ВСЁ ($maxRu)") { _, _ ->
            if (toStash) z.moveMoneyToStash(maxRu) else z.takeMoneyFromStash(maxRu)
        }
        .setNegativeButton("Отмена", null).show()
}

internal fun MainActivity.buildAdminPage(): LinearLayout {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(6)) }
    val sc = ScrollView(this)
    adminBodyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sc.addView(adminBodyBox)
    root.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    return root
}

internal fun MainActivity.refreshAdminTab() {
    val z = zone ?: return; val n = nostr ?: return
    adminBodyBox.removeAllViews()
    if (!n.isLocalUserAdmin())) return

    adminBodyBox.addView(TextView(this).apply {
        text = "☢ ТЕРМИНАЛ УПРАВЛЕНИЯ ЗОНОЙ (АДМИН)"
        setTextColor(Color.parseColor("#E53935")); textSize = 13f
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD); setPadding(0, 0, 0, dp(8))
    })

    val emRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    emRow.addView(Button(this).apply {
        text = "⚠️ ТРЕВОГА ВЫБРОСА"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.BLACK); background = pdaBox("#FFA726", "#FFA726", 4); setPadding(dp(6), dp(8), dp(6), dp(8))
        setOnClickListener { z.adminTriggerEmission(EmissionPhase.WARNING, 60) }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })

    emRow.addView(Button(this).apply {
        text = "☢ СТАРТ ВЫБРОСА"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.WHITE); background = pdaBox("#B71C1C", "#EF5350", 4); setPadding(dp(6), dp(8), dp(6), dp(8))
        setOnClickListener { z.adminTriggerEmission(EmissionPhase.ACTIVE, 90) }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })

    emRow.addView(Button(this).apply {
        text = "✅ СТОП"; textSize = 10f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.BLACK); background = pdaBox("#7FB069", "#7FB069", 4); setPadding(dp(6), dp(8), dp(6), dp(8))
        setOnClickListener { z.adminTriggerEmission(EmissionPhase.ENDED, 15) }
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f))
    adminBodyBox.addView(emRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

    adminBodyBox.addView(Button(this).apply {
        text = "📢 ОПУБЛИКОВАТЬ НОВОСТЬ / СОБЫТИЕ"; textSize = 11f
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#CFAF70", "#CFAF70", 4)
        setOnClickListener {
            val box = LinearLayout(this@refreshAdminTab).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
            val etT = EditText(this@refreshAdminTab).apply { hint = "Заголовок события" }
            val etB = EditText(this@refreshAdminTab).apply { hint = "Текст сводки" }
            box.addView(etT); box.addView(etB)
            AlertDialog.Builder(this@refreshAdminTab).setTitle("Новость от Штаба").setView(box)
                .setPositiveButton("В эфир") { _, _ -> z.adminPublishNews(etT.text.toString(), etB.text.toString()) }
                .setNegativeButton("Отмена", null).show()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

    adminBodyBox.addView(Button(this).apply {
        text = "💰 ВЫДАТЬ / СПИСАТЬ RU СТАЛКЕРУ"; textSize = 11f
        setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#3C4844", 4)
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
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

    adminBodyBox.addView(Button(this).apply {
        text = "📖 ДОБАВИТЬ СТАТЬЮ В ВИКИ ЗОНЫ"; textSize = 11f
        setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#3C4844", 4)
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
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

    adminBodyBox.addView(Button(this).apply {
        text = "⭐ НАЗНАЧИТЬ / СНЯТЬ АДМИНИСТРАТОРА"; textSize = 11f
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#7FB069", "#7FB069", 4)
        setOnClickListener { showManageAdminsDialog() }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

    adminBodyBox.addView(Button(this).apply {
        text = "🚫 БАН-ЛИСТ ЭФИРА (${n.bannedPubs.size})"; textSize = 11f
        setTextColor(Color.WHITE); background = pdaBox("#8E2424", "#EF5350", 4)
        setOnClickListener { showManageBansDialog() }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
    val srv = pdaService?.localRelay
    if (srv != null) {
        val srvCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pdaBox("#141C1A", if (srv.isRunning) "#7FB069" else "#3C4844", 6)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        srvCard.addView(TextView(this).apply {
         text = if (srv.isRunning) {
             "🖥 СЕРВЕР ЗОНЫ: АКТИВЕН (:8080)\nУзлов: ${srv.connectedClientsCount.get()} • Пакетов: ${srv.relayedEventsCount.get()}\nТуннель: ${srv.tunnelStatus}"
         } else {
             "🖥 СЕРВЕР ЗОНЫ (NOSTR-РЕЛЕЙ + TUNA): ВЫКЛ\nЗапуск своего российского сервера в 1 нажатие"
         }
            setTextColor(Color.parseColor(if (srv.isRunning) "#7FB069" else "#86948E"))
            textSize = 10.5f; typeface = Typeface.MONOSPACE
        })
        srvCard.addView(Button(this).apply {
            text = if (srv.isRunning) "⏹ ОСТАНОВИТЬ СЕРВЕР ЗОНЫ" else "▶ ЗАПУСТИТЬ СЕРВЕР ЗОНЫ (:8080)"
            textSize = 10.5f; minHeight = 0; minimumHeight = 0
            typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (srv.isRunning) Color.WHITE else Color.parseColor("#101413"))
            background = pdaBox(if (srv.isRunning) "#B71C1C" else "#7FB069", "#7FB069", 4)
            setPadding(dp(8), dp(7), dp(8), dp(7))
            setOnClickListener {
                if (srv.isRunning) srv.stop() else srv.start()
                refreshAdminTab()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        adminBodyBox.addView(srvCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
    }
    val logHeader = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, dp(4))
    }
    logHeader.addView(TextView(this).apply {
        text = "📡 ТЕРМИНАЛ ЭФИРА (${n.networkLog.size})"
        setTextColor(Color.parseColor("#7FB069"))
        textSize = 11.5f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

    val isPaused = adminBodyBox.tag == "PAUSE_LOG"
    logHeader.addView(Button(this).apply {
        text = if (isPaused) "▶ ПУСК" else "⏸ ПАУЗА"
        textSize = 9.5f; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413"))
        background = pdaBox(if (isPaused) "#7FB069" else "#CFAF70", "#CFAF70", 4)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setOnClickListener {
            adminBodyBox.tag = if (isPaused) null else "PAUSE_LOG"
            refreshAdminTab()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })

    logHeader.addView(Button(this).apply {
        text = "📋"
        textSize = 10f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setOnClickListener {
            val txt = n.networkLog.take(80).joinToString("\n")
            if (txt.isNotEmpty()) {
                val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("PDA_NET_LOG", txt))
                android.widget.Toast.makeText(this@refreshAdminTab, "📋 Лог эфира скопирован", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })

    logHeader.addView(Button(this).apply {
        text = "🧹"
        textSize = 10f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(8), dp(4), dp(8), dp(4))
        setOnClickListener {
            n.networkLog.clear()
            refreshAdminTab()
        }
    })
    adminBodyBox.addView(logHeader)

    if (!isPaused || adminBodyBox.childCount <= 7) {
        val logBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pdaBox("#0E1211", "#3C4844", 5)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        val lines = n.networkLog.take(60)
        val tvLog = TextView(this).apply {
            text = if (lines.isEmpty()) "Ожидание пакетов в эфире..." else lines.joinToString("\n")
            setTextColor(Color.parseColor("#A5D6A7"))
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        logBox.addView(tvLog)
        adminBodyBox.addView(logBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
}

private fun MainActivity.showManageAdminsDialog() {
    val z = zone ?: return
    val n = nostr ?: return
    val items = mutableListOf("➕ Назначить из списка контактов", "🔑 Назначить по PubKey (64 hex)")
    val modList = n.delegatedMods.toList()
    for (pk in modList) {
        val name = z.contacts[pk]?.callsign ?: pk.take(12) + "..."
        items.add("❌ Снять права: $name (#${pk.takeLast(4).uppercase(Locale.US)})")
    }
    AlertDialog.Builder(this)
        .setTitle("⭐ Администраторы Штаба")
        .setItems(items.toTypedArray()) { _, which ->
            when (which) {
                0 -> {
                    val peers = z.contacts.values.filter { !n.isAdminPubKey(it.pubHex) }
                    if (peers.isEmpty()) {
                        Toast.makeText(this, "Нет доступных контактов", Toast.LENGTH_SHORT).show()
                    } else {
                        val names = peers.map { "${it.callsign} #${it.pubHex.takeLast(4).uppercase(Locale.US)}" }.toTypedArray()
                        AlertDialog.Builder(this).setTitle("Выберите сталкера").setItems(names) { _, i ->
                            val p = peers[i]
                            z.adminSetModerator(p.pubHex, p.callsign, true)
                        }.show()
                    }
                }
                1 -> {
                    val inp = EditText(this).apply { hint = "64 символа PubKey" }
                    AlertDialog.Builder(this).setTitle("PubKey нового админа").setView(inp)
                        .setPositiveButton("Назначить") { _, _ ->
                            val pk = inp.text.toString().trim().lowercase(Locale.US)
                            if (pk.length == 64) z.adminSetModerator(pk, pk.take(8), true)
                            else Toast.makeText(this, "Нужно ровно 64 hex-символа", Toast.LENGTH_SHORT).show()
                        }.setNegativeButton("Отмена", null).show()
                }
                else -> {
                    val pk = modList.getOrNull(which - 2) ?: return@setItems
                    val name = z.contacts[pk]?.callsign ?: pk.take(8)
                    z.adminSetModerator(pk, name, false)
                }
            }
        }
        .setNegativeButton("Закрыть", null)
        .show()
}

private fun MainActivity.showManageBansDialog() {
    val z = zone ?: return
    val n = nostr ?: return
    val items = mutableListOf("🚫 Забанить по ключу PubKey (64 hex)")
    val banList = n.bannedPubs.toList()
    for (pk in banList) {
        items.add("✅ Разбанить: ${pk.take(12)}...#${pk.takeLast(4).uppercase(Locale.US)}")
    }
    AlertDialog.Builder(this)
        .setTitle("🚫 Глобальный бан-лист (${banList.size})")
        .setItems(items.toTypedArray()) { _, which ->
            if (which == 0) {
                val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
                val etPk = EditText(this).apply { hint = "64 hex-символа PubKey спамера" }
                val etReason = EditText(this).apply { hint = "Причина (необязательно)" }
                box.addView(etPk); box.addView(etReason)
                AlertDialog.Builder(this).setTitle("Заблокировать ключ").setView(box)
                    .setPositiveButton("Забанить") { _, _ ->
                        val pk = etPk.text.toString().trim().lowercase(Locale.US)
                        if (pk.length == 64) z.adminBanUser(pk, pk.take(8), etReason.text.toString().trim().ifEmpty { "Бан по ключу" })
                        else Toast.makeText(this, "Неверный формат PubKey", Toast.LENGTH_SHORT).show()
                    }.setNegativeButton("Отмена", null).show()
            } else {
                val pk = banList.getOrNull(which - 1) ?: return@setItems
                z.adminUnbanUser(pk)
            }
        }
        .setNegativeButton("Закрыть", null)
        .show()
}
internal fun MainActivity.showTerminalSettingsDialog() {
    val snd = pdaService?.sound ?: return
    val rad = pdaService?.radio
    val tg = pdaService?.tgBridge
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(10), dp(16), dp(6)) }
    val spSound = Spinner(this).apply {
        adapter = ArrayAdapter(this@showTerminalSettingsDialog, android.R.layout.simple_spinner_dropdown_item, listOf("🔊 КПК Сталкера (громко)", "🔉 Тихий тактический", "🔇 Без звука"))
        setSelection(snd.scheme)
    }
    val chkSysSilent = CheckBox(this).apply { text = "Молчать, если телефон в беззвучном режиме"; isChecked = snd.respectSystemSilent }
    val chkImpOnly = CheckBox(this).apply { text = "Пуши только на ЛС, Выбросы, RU и Взлом"; isChecked = snd.alertsOnlyImportant }
    val chkAutoRadio = CheckBox(this).apply { text = "Автоприём рации (сразу вслух при приёме)"; isChecked = rad?.autoPlayRadio ?: true }
    val chkTgBridge = CheckBox(this).apply { text = "Авто-шлюз Telegram (${tg?.statusLabel() ?: ""})"; isChecked = tg?.isBridgeAllowed ?: true }
    box.addView(TextView(this).apply { text = "Звуковой профиль:"; textSize = 12f }); box.addView(spSound)
    box.addView(chkSysSilent); box.addView(chkImpOnly); box.addView(chkAutoRadio); box.addView(chkTgBridge)

    val localCode = try {
        val pi = packageManager.getPackageInfo(packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
    } catch (_: Exception) { 1 }

    val tvVer = TextView(this).apply {
        text = "\nПрошивка КПК: ${ZoneConfig.appVersion(this@showTerminalSettingsDialog)} (код $localCode)"
        textSize = 11f
    }
    val btnCheckUpd = Button(this).apply {
        text = "🔄 ПРОВЕРИТЬ ОБНОВЛЕНИЕ НА GITHUB"
        textSize = 10.5f
        setTextColor(Color.parseColor("#101413"))
        background = pdaBox("#CFAF70", "#CFAF70", 4)
        setOnClickListener { checkAppUpdatesFromGithub(manual = true) }
    }
    box.addView(tvVer)
    box.addView(btnCheckUpd, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
    val act = this
    box.addView(Button(act).apply {
        text = "⏻ ВЫХОД ИЗ СИСТЕМЫ (ОСТАНОВИТЬ КПК)"
        textSize = 11f; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = pdaBox("#B71C1C", "#EF5350", 5)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setOnClickListener {
            AlertDialog.Builder(act)
                .setTitle("Выключение КПК")
                .setMessage("Остановить фоновый сервис, разорвать связь и полностью выйти из приложения?")
                .setPositiveButton("Выйти") { _, _ ->
                    try { pdaService?.localRelay?.stop() } catch (_: Exception) { }
                    try { act.stopService(android.content.Intent(act, ZonePdaService::class.java)) } catch (_: Exception) { }
                    act.finishAffinity()
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
    AlertDialog.Builder(act).setTitle("⚙ Настройки терминала").setView(box)
        .setPositiveButton("Сохранить") { _, _ ->
            snd.scheme = spSound.selectedItemPosition
            snd.respectSystemSilent = chkSysSilent.isChecked
            snd.alertsOnlyImportant = chkImpOnly.isChecked
            rad?.autoPlayRadio = chkAutoRadio.isChecked
            tg?.isBridgeAllowed = chkTgBridge.isChecked
            refreshAllPdaUi()
            Toast.makeText(act, "Настройки применены", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("Закрыть", null).show()
}
internal fun MainActivity.checkAppUpdatesFromGithub(manual: Boolean = false) {
    Thread {
        try {
            val url = java.net.URL("${ZoneConfig.UPDATE_CHECK_URL}?t=${System.currentTimeMillis()}")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                requestMethod = "GET"
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = org.json.JSONObject(body)
            val remoteCode = json.optInt("versionCode", 0)
            val remoteName = json.optString("versionName", "")
            val apkUrl = json.optString("apkUrl", ZoneConfig.TG_MINI_APP_URL)
            val notes = json.optString("notes", "Доступна новая версия терминала КПК.")

            val localCode = try {
                val pi = packageManager.getPackageInfo(packageName, 0)
                if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
            } catch (_: Exception) { 1 }

            runOnUiThread {
                if (remoteCode > localCode) {
                    zone?.addNewsLocal(
                        "СИСТЕМА ОБНОВЛЕНИЙ",
                        "📡 Доступна прошивка КПК v$remoteName",
                        "$notes\n\nСкачать: $apkUrl",
                        isAdmin = true
                    )
                    AlertDialog.Builder(this)
                        .setTitle("📡 Доступно обновление КПК v$remoteName")
                        .setMessage("$notes\n\nНажмите «Скачать», чтобы загрузить новый APK.")
                        .setPositiveButton("⬇ Скачать") { _, _ ->
                            try {
                                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(apkUrl)))
                            } catch (_: Exception) { }
                        }
                        .setNegativeButton("Позже", null)
                        .show()
                } else if (manual) {
                    Toast.makeText(this, "✅ У вас актуальная версия КПК (${ZoneConfig.appVersion(this)})", Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: Exception) {
            if (manual) {
                runOnUiThread {
                    Toast.makeText(this, "Не удалось проверить обновления (нет связи с GitHub)", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }.start()
}
