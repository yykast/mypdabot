package com.example.stalkerpda

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.osmdroid.util.GeoPoint
import java.util.Locale

internal fun MainActivity.buildQuestsPage(): LinearLayout {
    val root = LinearLayout(this).apply {
        orientation = if (isLandscapePda) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }

    val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val topRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    topRow.addView(TextView(this).apply {
        text = "📋 КОНТРАКТЫ"
        setTextColor(Color.parseColor("#CFAF70"))
        textSize = 13f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
    }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

    topRow.addView(Button(this).apply {
        text = "🗑 АРХИВ"; textSize = 10f; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaParallelogram("#252E2B", "#3C4844", false, 7); setPadding(dp(11), dp(6), dp(11), dp(6))
        setOnClickListener { zone?.clearArchivedQuests() }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })

    topRow.addView(Button(this).apply {
        text = "+ ЗАКАЗ"; textSize = 10f; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#7FB069", "#7FB069", true, 7)
        setPadding(dp(11), dp(6), dp(11), dp(6))
        setOnClickListener { showCreateQuestDialog() }
    })
    leftCol.addView(topRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

    val sc = ScrollView(this)
    questsListBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sc.addView(questsListBox)
    leftCol.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    if (isLandscapePda) {
        root.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.9f).apply { marginEnd = dp(6) })
        val rightScroll = ScrollView(this).apply { background = pdaBox("#141917", "#3C4844", 6); setPadding(dp(10), dp(8), dp(10), dp(8)) }
        questDetailBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightScroll.addView(questDetailBox)
        root.addView(rightScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.1f))
    } else {
        questDetailBox = null
        root.addView(leftCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }
    return root
}

private fun formatQuestTimeLeft(expiresAtMs: Long): String {
    if (expiresAtMs <= 0L) return ""
    val remSec = ((expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
    if (remSec == 0L) return " • Истёк"
    val h = remSec / 3600L
    val m = (remSec % 3600L) / 60L
    return if (h >= 24L) " • ${h / 24L}д ${h % 24L}ч" else if (h > 0L) " • ${h}ч ${m}м" else " • ${m}м"
}

private fun MainActivity.populateQuestBody(box: LinearLayout, q: ZoneQuest, z: ZoneEngine) {
    val myPub = nostr?.pubKeyHex ?: ""
    val isCreator = q.issuerPubHex.equals(myPub, true)
    val stateLabel = when (q.state) {
        1 -> "В РАБОТЕ"; 2 -> "ВЫПОЛНЕНО"; 3 -> "ПРОВАЛЕНО"; else -> "ДОСТУПНО"
    }
    val typeTag = if (q.isMultiUser) " [ДЛЯ ВСЕХ]" else if (q.isOfficial) " [ШТАБ]" else ""
    box.addView(TextView(this).apply {
        text = "${q.title}  [$stateLabel]$typeTag"
        setTextColor(Color.parseColor(if (q.isOfficial) "#CFAF70" else "#DCE3DF"))
        textSize = 12.5f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
    })
    box.addView(TextView(this).apply {
        text = "Заказчик: ${q.issuerCall} • ${q.rewardRu} RU (+${q.rewardXp} XP)${formatQuestTimeLeft(q.expiresAtMs)}"
        setTextColor(Color.parseColor("#7FB069"))
        textSize = 10.5f; typeface = Typeface.MONOSPACE; setPadding(0, dp(2), 0, dp(4))
    })
    if (q.description.isNotEmpty()) {
        box.addView(TextView(this).apply {
            text = q.description; setTextColor(Color.parseColor("#DCE3DF"))
            textSize = 12f; typeface = Typeface.MONOSPACE
        })
    }

    if (isCreator && q.pendingReviewerPubHex.isNotEmpty()) {
        val revRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
        revRow.addView(Button(this).apply {
            text = "✔ ПРИНЯТЬ (${q.pendingReviewerCall})"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#7FB069", "#7FB069", true, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener { z.approveQuestSubmission(q.id) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
        revRow.addView(Button(this).apply {
            text = "✖ ОТКЛОНИТЬ"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.WHITE); background = pdaParallelogram("#B71C1C", "#EF5350", true, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener { z.rejectQuestSubmission(q.id) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        box.addView(revRow)
    }

    val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
    if (q.state == 0 && (!isCreator || q.isOfficial)) {
        btnRow.addView(Button(this).apply {
            text = "ПРИНЯТЬ"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#CFAF70", "#CFAF70", true, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener { z.acceptQuest(q.id); refreshAllPdaUi() }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    }
    if (q.state == 1) {
        btnRow.addView(Button(this).apply {
            text = "✅ СДАТЬ"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#7FB069", "#7FB069", true, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener {
                if (q.secretCode.isNotEmpty()) {
                    val inp = EditText(this@populateQuestBody).apply { hint = "Код подтверждения" }
                    AlertDialog.Builder(this@populateQuestBody).setTitle("Введите код задания").setView(inp)
                        .setPositiveButton("Подтвердить") { _, _ ->
                            if (inp.text.toString().trim().equals(q.secretCode, true)) z.completeQuest(q.id, "Сдано по коду")
                            else Toast.makeText(this@populateQuestBody, "Неверный код!", Toast.LENGTH_SHORT).show()
                        }.setNegativeButton("Отмена", null).show()
                } else {
                    z.requestQuestReview(q.id)
                }
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    }
    if (q.targetLat != null && q.targetLon != null) {
        btnRow.addView(Button(this).apply {
            text = "🎯 КАРТА"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#DCE3DF")); background = pdaParallelogram("#252E2B", "#3C4844", false, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener { isMapLayerMode = true; switchPdaTab(0); osmMap?.controller?.animateTo(GeoPoint(q.targetLat, q.targetLon)) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    }
    if ((q.state == 0 || q.state == 1) && (isCreator || q.state == 1)) {
        btnRow.addView(Button(this).apply {
            text = if (isCreator) "❌ ОТМЕНА" else "↩ ОТКАЗ"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.WHITE); background = pdaParallelogram("#8E2424", "#C62828", true, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener { z.cancelOrAbandonQuest(q.id) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    }
    if (!isCreator && nostr?.isLocalUserAdmin() == true) {
        btnRow.addView(Button(this).apply {
            text = "🗑 УДАЛИТЬ"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.WHITE); background = pdaParallelogram("#8E2424", "#EF5350", true, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener {
                AlertDialog.Builder(this@populateQuestBody)
                    .setTitle("Удалить контракт?")
                    .setMessage("Удалить задание «${q.title}» от ${q.issuerCall} у всех сталкеров?")
                    .setPositiveButton("Удалить") { _, _ -> z.adminDeleteQuest(q.id) }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
    if (btnRow.childCount > 0) box.addView(btnRow)
}
internal fun MainActivity.refreshQuestsTab() {
    val p2 = pageViews.getOrNull(2) as? android.widget.LinearLayout
    if (nostr?.hasActiveGame() != true) {
        p2?.let { if (it.tag != "GAME_GATE") { it.tag = "GAME_GATE"; renderGameGateOverlay(it) } }
        return
    } else if (p2?.tag == "GAME_GATE") {
        p2.tag = null; p2.removeAllViews()
        val rebuilt = buildQuestsPage()
        while (rebuilt.childCount > 0) { val ch = rebuilt.getChildAt(0); rebuilt.removeViewAt(0); p2.addView(ch) }
    }
    val z = zone ?: return
    questsListBox.removeAllViews()
    questDetailBox?.removeAllViews()

    if (z.quests.isEmpty()) {
        questsListBox.addView(TextView(this).apply {
            text = "Активных контрактов пока нет.\nНажмите «+ ЗАКАЗ» или дождитесь сводки от Штаба."
            setTextColor(Color.parseColor("#86948E")); textSize = 12f
            typeface = Typeface.MONOSPACE; setPadding(dp(8), dp(16), dp(8), dp(16))
        })
        return
    }

    if (selectedQuestId == null || z.quests.none { it.id == selectedQuestId }) {
        selectedQuestId = z.quests.first().id
    }

    for (q in z.quests) {
        if (isLandscapePda) {
            val isSel = (q.id == selectedQuestId)
            val stateLabel = when (q.state) { 1 -> "В РАБОТЕ"; 2 -> "ВЫПОЛНЕНО"; 3 -> "ПРОВАЛЕНО"; else -> "ДОСТУПНО" }
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = pdaBox(if (isSel) "#242E2B" else "#181E1C", if (isSel) "#CFAF70" else "#3C4844", 6)
                setPadding(dp(9), dp(7), dp(9), dp(7))
                setOnClickListener { selectedQuestId = q.id; refreshQuestsTab() }
            }
            item.addView(TextView(this).apply {
                text = "${q.title} [$stateLabel]"
                setTextColor(Color.parseColor(if (isSel || q.isOfficial) "#CFAF70" else "#DCE3DF"))
                textSize = 11.5f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            })
            item.addView(TextView(this).apply {
                text = "${q.rewardRu} RU • ${q.issuerCall}${formatQuestTimeLeft(q.expiresAtMs)}"
                setTextColor(Color.parseColor("#7FB069")); textSize = 10f; typeface = Typeface.MONOSPACE
            })
            questsListBox.addView(item, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })
            if (isSel) questDetailBox?.let { populateQuestBody(it, q, z) }
        } else {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = pdaBox("#181E1C", if (q.isOfficial) "#CFAF70" else "#3C4844", 6)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            populateQuestBody(card, q, z)
            questsListBox.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
    }
}

private fun MainActivity.showCreateQuestDialog() {
    val z = zone ?: return
    val isAdm = nostr?.isLocalUserAdmin() == true
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
    val etTitle = EditText(this).apply { hint = "Название задания" }
    val etDesc = EditText(this).apply { hint = "Описание и условия" }
    val etReward = EditText(this).apply { hint = "Награда RU (баланс: ${z.pocketBalanceRu})"; inputType = InputType.TYPE_CLASS_NUMBER }
    val etCode = EditText(this).apply { hint = "Секретный код сдачи (необязательно)" }

    val durLabels = listOf("Срок: Бессрочно", "Срок: 1 час", "Срок: 1 день (24 ч)", "Срок: 1 неделя (7 дн.)")
    val durValues = listOf(0L, 3_600_000L, 86_400_000L, 604_800_000L)
    val spDur = Spinner(this).apply {
        adapter = ArrayAdapter(this@showCreateQuestDialog, android.R.layout.simple_spinner_dropdown_item, durLabels)
    }

    val center = osmMap?.mapCenter
    val hasCrosshair = isMapLayerMode && center != null
    val rg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
    val rbNone = RadioButton(this).apply {
        id = android.view.View.generateViewId()
        text = "Без GPS-точки (сдача по коду/вручную)"
    }
    val rbGps = RadioButton(this).apply {
        id = android.view.View.generateViewId()
        text = String.format(Locale.US, "📍 По моим GPS (%.4f, %.4f)", z.myLat, z.myLon)
    }
    val rbAim = RadioButton(this).apply {
        id = android.view.View.generateViewId()
        val aLat = center?.latitude ?: z.myLat; val aLon = center?.longitude ?: z.myLon
        text = String.format(Locale.US, "🎯 По прицелу карты (%.4f, %.4f)", aLat, aLon)
    }
    rg.addView(rbNone); rg.addView(rbGps); rg.addView(rbAim)
    rg.check(
        when {
            hasCrosshair -> rbAim.id
            z.hasGps -> rbGps.id
            else -> rbNone.id
        }
    )
    box.addView(etTitle); box.addView(etDesc); box.addView(etReward); box.addView(etCode); box.addView(spDur); box.addView(rg)
    val chkMulti = CheckBox(this).apply { text = "Общее для всех (многоразовое задание Штаба)"; isChecked = true }
    if (isAdm) box.addView(chkMulti)
    AlertDialog.Builder(this)
        .setTitle("📋 Новое задание / Контракт")
        .setView(box)
        .setPositiveButton("Опубликовать") { _, _ ->
            val tt = etTitle.text.toString().trim()
            if (tt.isEmpty()) return@setPositiveButton
            val ru = etReward.text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0
            val (lat, lon) = when {
                rbAim.isChecked && center != null -> center.latitude to center.longitude
                rbGps.isChecked -> z.myLat to z.myLon
                else -> null to null
            }
            val durMs = durValues[spDur.selectedItemPosition]
            z.createAndPublishQuest(tt, etDesc.text.toString().trim(), ru, 150, lat, lon, 45, etCode.text.toString(), isAdm && chkMulti.isChecked, durMs)
        }
        .setNegativeButton("Отмена", null)
        .show()
}

internal fun MainActivity.buildWikiPage(): LinearLayout {
    val root = LinearLayout(this).apply {
        orientation = if (isLandscapePda) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }

    val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val catScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
    val catRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    for (cat in ZoneWiki.CATEGORIES) {
        val isAct = (wikiFilterCat == cat)
        catRow.addView(Button(this).apply {
            tag = "wiki_cat_$cat"
            text = cat; textSize = 10f; minHeight = 0; minimumHeight = 0
            typeface = Typeface.MONOSPACE; setTextColor(Color.parseColor(if (isAct) "#CFAF70" else "#DCE3DF"))
            background = pdaParallelogram(if (isAct) "#28322F" else "#202825", if (isAct) "#CFAF70" else "#3C4844", isAct, 7)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { wikiFilterCat = cat; refreshWikiTab() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    }
    catScroll.addView(catRow)
    leftCol.addView(catScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
    leftCol.addView(Button(this).apply {
        text = "🔄 ОБНОВИТЬ ВИКИ ИЗ СЕТИ"
        textSize = 10f
        minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE
        setTextColor(Color.parseColor("#CFAF70"))
        background = pdaParallelogram("#202825", "#3C4844", false, 7)
        setPadding(dp(10), dp(5), dp(10), dp(5))
        setOnClickListener {
            zone?.fetchOnlineWiki()
            Toast.makeText(this@buildWikiPage, "Синхронизация базы знаний...", Toast.LENGTH_SHORT).show()
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

    val sc = ScrollView(this)
    wikiListBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sc.addView(wikiListBox)
    leftCol.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    if (isLandscapePda) {
        root.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f).apply { marginEnd = dp(6) })
        val rightScroll = ScrollView(this).apply { background = pdaBox("#141917", "#3C4844", 6); setPadding(dp(12), dp(10), dp(12), dp(10)) }
        wikiDetailBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rightScroll.addView(wikiDetailBox)
        root.addView(rightScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f))
    } else {
        wikiDetailBox = null
        root.addView(leftCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }
    return root
}

internal fun MainActivity.refreshWikiTab() {
    val z = zone ?: return
    val wikiPage = pageViews.getOrNull(3)
    for (cat in ZoneWiki.CATEGORIES) {
        val btn = wikiPage?.findViewWithTag<Button>("wiki_cat_$cat")
        val isAct = (wikiFilterCat == cat)
        btn?.background = pdaParallelogram(if (isAct) "#28322F" else "#202825", if (isAct) "#CFAF70" else "#3C4844", isAct, 7)
        btn?.setTextColor(Color.parseColor(if (isAct) "#CFAF70" else "#DCE3DF"))
    }
    wikiListBox.removeAllViews()
    wikiDetailBox?.removeAllViews()

    val filtered = if (wikiFilterCat == "Все") z.wikiEntries else z.wikiEntries.filter { it.category.equals(wikiFilterCat, true) }
    if (filtered.isEmpty()) return
    if (selectedWikiId == null || filtered.none { it.id == selectedWikiId }) {
        selectedWikiId = filtered.first().id
    }

    for (entry in filtered) {
        val isSel = isLandscapePda && (entry.id == selectedWikiId)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pdaBox(if (isSel) "#242E2B" else "#181E1C", if (isSel) "#CFAF70" else "#3C4844", 6)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener {
                if (isLandscapePda) {
                    selectedWikiId = entry.id
                    refreshWikiTab()
                } else {
                    val tvMsg = TextView(this@refreshWikiTab).apply {
                        autoLinkMask = android.text.util.Linkify.WEB_URLS
                        linksClickable = true
                        movementMethod = android.text.method.LinkMovementMethod.getInstance()
                        setTextColor(Color.parseColor("#DCE3DF"))
                        setLinkTextColor(Color.parseColor("#7FB069"))
                        textSize = 13f
                        typeface = Typeface.MONOSPACE
                        setPadding(dp(18), dp(12), dp(18), dp(6))
                        text = "Опасность / Класс: ${entry.dangerLevel}\n\n${entry.summary}\n\n${entry.details}"
                    }
                    AlertDialog.Builder(this@refreshWikiTab)
                        .setTitle("${entry.title} [${entry.category}]")
                        .setView(tvMsg)
                        .setPositiveButton("Закрыть", null)
                        .show()
                }
            }
        }
        card.addView(TextView(this).apply {
            text = "${entry.title}  •  [${entry.category}]"
            setTextColor(Color.parseColor("#CFAF70")); textSize = 12f
            typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        })
        card.addView(TextView(this).apply {
            text = "Класс: ${entry.dangerLevel} — ${entry.summary}"
            setTextColor(Color.parseColor("#DCE3DF")); textSize = 11f
            typeface = Typeface.MONOSPACE; setPadding(0, dp(3), 0, 0)
        })
        wikiListBox.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })

        if (isSel) {
            wikiDetailBox?.apply {
                addView(TextView(this@refreshWikiTab).apply {
                    text = "${entry.title}  [${entry.category}]"
                    setTextColor(Color.parseColor("#CFAF70")); textSize = 14f
                    typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(this@refreshWikiTab).apply {
                    autoLinkMask = android.text.util.Linkify.WEB_URLS
                    linksClickable = true
                    movementMethod = android.text.method.LinkMovementMethod.getInstance()
                    setTextColor(Color.parseColor("#DCE3DF"))
                    setLinkTextColor(Color.parseColor("#7FB069"))
                    textSize = 12.5f; typeface = Typeface.MONOSPACE
                    text = "${entry.summary}\n\n${entry.details}"
                })
            }
        }
    }
}
