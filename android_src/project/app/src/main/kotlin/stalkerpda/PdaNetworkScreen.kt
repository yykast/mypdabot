package com.example.stalkerpda

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

internal fun MainActivity.buildNetworkPage(): LinearLayout {
    val root = LinearLayout(this).apply {
        orientation = if (isLandscapePda) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
    }

    val subBar = LinearLayout(this).apply {
        orientation = if (isLandscapePda) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    }
    val subNames = listOf("💬 ЧАТЫ", "📰 СВОДКА", "👥 КОНТАКТЫ")
    subNames.forEachIndexed { idx, label ->
        val b = Button(this).apply {
            tag = "net_sub_$idx"
            text = label
            textSize = 10.5f
            minHeight = 0; minimumHeight = 0
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#DCE3DF"))
            background = pdaParallelogram("#181E1C", "#3C4844", false, 7)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener { networkSubTab = idx; refreshNetworkTab() }
        }
        if (isLandscapePda) {
            subBar.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        } else {
            subBar.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (idx < 2) marginEnd = dp(4) })
        }
    }

    netChannelsBox = LinearLayout(this).apply {
        orientation = if (isLandscapePda) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
    }

    netBodyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val dmHeaderBox = LinearLayout(this).apply {
        tag = "dm_header_box"
        orientation = LinearLayout.VERTICAL
    }
    netBodyBox.addView(dmHeaderBox)

    chatScroll = ScrollView(this)
    chatListBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    chatScroll.addView(chatListBox)
    netBodyBox.addView(chatScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    netInputBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = pdaBox("#181E1C", "#3C4844", 6)
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    val btnGps = TextView(this).apply {
        text = "📍"; tag = "BTN_GPS"; visibility = if (nostr?.hasActiveGame() == true && !activeChannelCode.equals(NostrZoneClient.PUBLIC_ROOM, true)) android.view.View.VISIBLE else android.view.View.GONE; textSize = 18f; setPadding(dp(6), dp(4), dp(6), dp(4))
        setOnClickListener { zone?.sendChatMessage("", chatPeerPubOrAll, attachGps = true, roomOverride = activeChannelCode) }
    }
    etChatInput = EditText(this).apply {
        hint = "Сообщение в эфир..."
        setTextColor(Color.parseColor("#DCE3DF"))
        setHintTextColor(Color.parseColor("#86948E"))
        textSize = 13f; typeface = Typeface.MONOSPACE; background = null
    }
    val pttHandler = Handler(Looper.getMainLooper())
    var pttStartMs = 0L
    val pttTicker = object : Runnable {
        override fun run() {
            if (radio?.isRecording == true) {
                val sec = ((System.currentTimeMillis() - pttStartMs) / 1000L).toInt().coerceIn(0, 6)
                etChatInput.hint = "🔴 ЭФИР: ${sec}/6 сек..."
                pttHandler.postDelayed(this, 250L)
            }
        }
    }
    var pendingVoiceB64: String? = null
    var pendingVoiceSec: Int = 0
    val draftBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = pdaBox("#13261C", "#7FB069", 5); setPadding(dp(8), dp(4), dp(8), dp(4)); visibility = View.GONE
    }
    val btnDraftPlay = Button(this).apply {
        text = "▶"; textSize = 11f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#7FB069", "#7FB069", true, 5); setPadding(dp(10), dp(4), dp(10), dp(4))
        setOnClickListener {
            val b = pendingVoiceB64 ?: return@setOnClickListener
            radio?.togglePlayBase64("DRAFT_VOICE", b)
            text = if (radio?.playingMsgId == "DRAFT_VOICE" && radio?.isPaused != true) "⏸" else "▶"
        }
    }
    val tvDraftLabel = TextView(this).apply { text = "🎙 Готово: 0:00"; setTextColor(Color.parseColor("#DCE3DF")); textSize = 11f; typeface = Typeface.MONOSPACE }
    val btnDraftDel = Button(this).apply {
        text = "✕"; textSize = 11f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#FF5252")); background = pdaBox("#181E1C", "#FF5252", 4); setPadding(dp(9), dp(4), dp(9), dp(4))
        setOnClickListener {
            if (radio?.playingMsgId == "DRAFT_VOICE") radio?.stopPlayback()
            pendingVoiceB64 = null; pendingVoiceSec = 0; draftBar.visibility = View.GONE; etChatInput.visibility = View.VISIBLE; for (i in 0 until netInputBar.childCount) { val ch = netInputBar.getChildAt(i); if (ch != draftBar && ch != etChatInput) ch.visibility = View.VISIBLE }
        }
    }
    val btnDraftSend = Button(this).apply {
        text = "➤"; textSize = 12f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#7FB069", "#7FB069", 4); setPadding(dp(11), dp(4), dp(11), dp(4))
        setOnClickListener {
            val b = pendingVoiceB64 ?: return@setOnClickListener; val sec = pendingVoiceSec
            if (radio?.playingMsgId == "DRAFT_VOICE") radio?.stopPlayback()
            pendingVoiceB64 = null; pendingVoiceSec = 0; draftBar.visibility = View.GONE; etChatInput.visibility = View.VISIBLE; for (i in 0 until netInputBar.childCount) { val ch = netInputBar.getChildAt(i); if (ch != draftBar && ch != etChatInput) ch.visibility = View.VISIBLE }
            zone?.sendVoiceMessage(b, sec, chatPeerPubOrAll, activeChannelCode)
        }
    }
    draftBar.addView(btnDraftPlay, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
    draftBar.addView(tvDraftLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    draftBar.addView(btnDraftDel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
    draftBar.addView(btnDraftSend)
    val btnPtt = Button(this).apply {
        text = "🎙"; textSize = 14f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#7FB069", 4); setPadding(dp(12), dp(6), dp(12), dp(6))
        @Suppress("ClickableViewAccessibility")
        setOnTouchListener { v, ev ->
            val r = radio ?: return@setOnTouchListener false
            val isTap = r.tapToTalkMode
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    if (isTap && r.isRecording) {
                        pttHandler.removeCallbacks(pttTicker); v.background = pdaBox("#252E2B", "#7FB069", 4)
                        val roomTitle = nostr?.getChannelDisplayTitle(activeChannelCode) ?: activeChannelCode
                        etChatInput.hint = if (chatPeerPubOrAll == "ALL") "В канал ($roomTitle)..." else "Лично для $chatPeerTitle..."
                        val res = r.stopAndEncode()
                        if (res != null) { pendingVoiceB64 = res.first; pendingVoiceSec = res.second; tvDraftLabel.text = "🎙 Готово: 0:0${res.second}"; btnDraftPlay.text = "▶"; etChatInput.visibility = View.GONE; for (i in 0 until netInputBar.childCount) { val ch = netInputBar.getChildAt(i); if (ch != draftBar && ch != etChatInput) ch.visibility = View.GONE }; draftBar.visibility = View.VISIBLE }
                        return@setOnTouchListener true
                    }
                    if (!r.hasMicPermission()) { Toast.makeText(this@buildNetworkPage, "Нет разрешения на микрофон", Toast.LENGTH_SHORT).show(); return@setOnTouchListener true }
                    if (r.startRecording()) { pttStartMs = System.currentTimeMillis(); v.background = pdaBox("#B71C1C", "#FF5252", 4); etChatInput.hint = "🔴 ЭФИР: 0/6 сек..."; pttHandler.postDelayed(pttTicker, 250L) }
                    true
                }
                MotionEvent.ACTION_MOVE -> true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (isTap) return@setOnTouchListener true
                    pttHandler.removeCallbacks(pttTicker); v.background = pdaBox("#252E2B", "#7FB069", 4)
                    val roomTitle = nostr?.getChannelDisplayTitle(activeChannelCode) ?: activeChannelCode
                    etChatInput.hint = if (chatPeerPubOrAll == "ALL") "В канал ($roomTitle)..." else "Лично для $chatPeerTitle..."
                    val res = r.stopAndEncode()
                    if (res != null) zone?.sendVoiceMessage(res.first, res.second, chatPeerPubOrAll, activeChannelCode)
                    true
                }
                else -> false
            }
        }
    }
    val btnSend = Button(this).apply {
        text = "➤"; textSize = 14f; minWidth = 0; minimumWidth = 0
        setTextColor(Color.parseColor("#101413"))
        background = pdaBox("#CFAF70", "#CFAF70", 4)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener {
            val txt = etChatInput.text.toString()
            if (zone?.sendChatMessage(txt, chatPeerPubOrAll, attachGps = false, roomOverride = activeChannelCode) == true) {
                etChatInput.setText("")
            }
        }
    }
    netInputBar.addView(btnGps)
    netInputBar.addView(draftBar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    netInputBar.addView(etChatInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    netInputBar.addView(btnPtt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
    netInputBar.addView(btnSend)
    netBodyBox.addView(netInputBar)

    if (isLandscapePda) {
        val leftPane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pdaBox("#141917", "#3C4844", 6)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        leftPane.addView(subBar)
        val chScroll = ScrollView(this).apply { addView(netChannelsBox) }
        leftPane.addView(chScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(12) })
        root.addView(leftPane, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.42f).apply { marginEnd = dp(6) })
        root.addView(netBodyBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
    } else {
        root.addView(subBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
        val hScroll = HorizontalScrollView(this).apply {
            tag = "portrait_ch_bar"
            isHorizontalScrollBarEnabled = false
            addView(netChannelsBox)
        }
        root.addView(hScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })
        root.addView(netBodyBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }
    return root
}

private fun MainActivity.buildDialogChips(z: ZoneEngine, n: NostrZoneClient?) {
    netChannelsBox.removeAllViews()
    val lp = if (isLandscapePda) LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) }
    else LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) }

    val pubUnr = z.channelUnread[NostrZoneClient.PUBLIC_ROOM] ?: 0
    val pubAct = (networkSubTab == 0 && chatPeerPubOrAll == "ALL" && activeChannelCode == NostrZoneClient.PUBLIC_ROOM)
    val pubChip = TextView(this).apply {
        isClickable = true
        isFocusable = true
        text = "📡 ${NostrZoneClient.PUBLIC_ROOM}${if (pubUnr > 0) " (+$pubUnr)" else ""}"
        textSize = 10.5f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor(if (pubAct) "#101413" else "#CFAF70"))
        background = pdaBox(if (pubAct) "#CFAF70" else "#1E2623", "#CFAF70", 4)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        setOnClickListener {
            z.channelUnread[NostrZoneClient.PUBLIC_ROOM] = 0
            chatPeerPubOrAll = "ALL"; activeChannelCode = NostrZoneClient.PUBLIC_ROOM; networkSubTab = 0
            refreshAllPdaUi()
        }
        setOnLongClickListener {
            AlertDialog.Builder(this@buildDialogChips)
                .setTitle("Канал ${NostrZoneClient.PUBLIC_ROOM}")
                .setMessage("Очистить историю сообщений общего канала у себя?")
                .setPositiveButton("Очистить") { _, _ ->
                    z.clearChannelHistory(NostrZoneClient.PUBLIC_ROOM)
                    refreshAllPdaUi()
                }
                .setNegativeButton("Отмена", null)
                .show()
            true
        }
    }
    netChannelsBox.addView(pubChip, lp)

    for (ch in n?.privateChannels.orEmpty()) {
        val unr = z.channelUnread[ch.code] ?: 0
        val isAct = (networkSubTab == 0 && chatPeerPubOrAll == "ALL" && activeChannelCode == ch.code)
        val chip = TextView(this).apply {
            isClickable = true
            isFocusable = true
            text = "🔒 ${ch.displayTitle()}${if (unr > 0) " (+$unr)" else ""}"
            textSize = 10.5f; typeface = Typeface.MONOSPACE
            if (isAct || unr > 0) setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(if (isAct) "#101413" else if (unr > 0) "#FFA726" else "#CFAF70"))
            background = pdaBox(if (isAct) "#CFAF70" else "#181E1C", "#CFAF70", 4)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                z.channelUnread[ch.code] = 0
                chatPeerPubOrAll = "ALL"; activeChannelCode = ch.code; networkSubTab = 0
                refreshAllPdaUi()
            }
            setOnLongClickListener { showChannelManageDialog(ch.code); true }
        }
        netChannelsBox.addView(chip, lp)
    }

    if (n?.hasActiveGame() == true) {
        val unrG = z.channelUnread["GAME_MAIN"] ?: 0
        val isActG = (networkSubTab == 0 && chatPeerPubOrAll == "ALL" && activeChannelCode.equals("GAME_MAIN", true))
        val gChip = TextView(this).apply {
            isClickable = true; isFocusable = true
            text = "🎮 ЭФИР ИГРЫ${if (unrG > 0) " (+$unrG)" else ""}"
            textSize = 10.5f; typeface = Typeface.MONOSPACE
            if (isActG || unrG > 0) setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(if (isActG) "#101413" else if (unrG > 0) "#FFA726" else "#7FB069"))
            background = pdaBox(if (isActG) "#7FB069" else "#181E1C", "#7FB069", 4)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                z.channelUnread["GAME_MAIN"] = 0
                chatPeerPubOrAll = "ALL"; activeChannelCode = "GAME_MAIN"; networkSubTab = 0
                refreshAllPdaUi()
            }
        }
        netChannelsBox.addView(gChip, lp)
    }

    if (n?.hasActiveGame() == true && (n.privateChannels.size) < NostrZoneClient.MAX_PRIVATE_CHANNELS) {
        val addChip = TextView(this).apply {
            isClickable = true
            isFocusable = true
            text = "+ КАНАЛ"; textSize = 10.5f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#7FB069")); background = pdaBox("#181E1C", "#7FB069", 4)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { showJoinOrCreateChannelDialog() }
        }
        netChannelsBox.addView(addChip, lp)
    }

    val activeDmContacts = z.contacts.values
        .filter { c ->
            !c.callsign.equals("BRIDGE", true) && (
                c.unreadCount > 0 ||
                    chatPeerPubOrAll.equals(c.pubHex, true) ||
                    z.chatHistory.any { m ->
                        (m.isOutgoing && m.recipient.equals(c.pubHex, true)) ||
                            (!m.isOutgoing && m.senderPubHex.equals(c.pubHex, true) && m.recipient != "ALL")
                    }
            )
        }
        .sortedByDescending { it.lastSeenMs }

    for (c in activeDmContacts) {
        val isAct = (networkSubTab == 0 && chatPeerPubOrAll.equals(c.pubHex, true))
        val unr = if (c.unreadCount > 0) " (+${c.unreadCount})" else ""
        val chip = TextView(this).apply {
            isClickable = true
            isFocusable = true
            text = "💬 ${c.callsign}$unr"
            textSize = 10.5f; typeface = Typeface.MONOSPACE
            if (isAct || c.unreadCount > 0) setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(if (isAct) "#101413" else if (c.unreadCount > 0) "#FFA726" else "#DCE3DF"))
            background = pdaBox(if (isAct) "#7FB069" else "#181E1C", if (isAct || c.unreadCount > 0) "#7FB069" else "#3C4844", 4)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                c.unreadCount = 0; z.saveContacts()
                chatPeerPubOrAll = c.pubHex; chatPeerTitle = c.callsign; networkSubTab = 0
                refreshAllPdaUi()
            }
        }
        netChannelsBox.addView(chip, lp)
    }
}

private var lastRenderedNetFingerprint: String = ""

internal fun MainActivity.refreshNetworkTab() {
    val z = zone ?: return
    val showGps = (nostr?.hasActiveGame() == true) && (chatPeerPubOrAll != "ALL" || !activeChannelCode.equals(NostrZoneClient.PUBLIC_ROOM, true))
    pageViews.getOrNull(1)?.findViewWithTag<android.view.View>("BTN_GPS")?.visibility = if (showGps) android.view.View.VISIBLE else android.view.View.GONE
    val n = nostr
    val roomTitle = n?.getChannelDisplayTitle(activeChannelCode) ?: activeChannelCode

    val isTyping = try { etChatInput.hasFocus() } catch (_: Exception) { false }
    val fp = buildString {
        append(networkSubTab).append('|').append(chatPeerPubOrAll).append('|').append(activeChannelCode).append('|')
        append(z.chatHistory.size).append('|')
        append(z.chatHistory.lastOrNull()?.id).append('|')
        append(z.chatHistory.lastOrNull()?.text?.endsWith(" ✓✓")).append('|')
        append(z.newsFeed.size).append('|').append(z.newsFeed.firstOrNull()?.id).append('|')
        append(z.contacts.size).append('|')
        append(z.contacts.values.sumOf { it.unreadCount }).append('|')
        append(z.channelUnread.values.sum()).append('|')
        append(n?.privateChannels?.size ?: 0).append('|')
        append(radio?.playingMsgId ?: "").append('|').append(radio?.isPaused ?: false)
    }
    if (fp == lastRenderedNetFingerprint && chatListBox.childCount > 0) {
        return
    }
    lastRenderedNetFingerprint = fp

    val prevScrollY = chatScroll.scrollY
    val childH = chatScroll.getChildAt(0)?.height ?: 0
    val scrollH = chatScroll.height
    val wasAtBottom = (childH - (prevScrollY + scrollH)) < dp(100) || childH == 0

    for (idx in 0..2) {
        val btn = pageViews.getOrNull(1)?.findViewWithTag<Button>("net_sub_$idx")
        val act = (networkSubTab == idx)
        btn?.background = pdaParallelogram(if (act) "#28322F" else "#181E1C", if (act) "#CFAF70" else "#3C4844", act, 7)
        btn?.setTextColor(Color.parseColor(if (act) "#CFAF70" else "#DCE3DF"))
    }
    if (!isTyping) {
        pageViews.getOrNull(1)?.findViewWithTag<View>("portrait_ch_bar")?.visibility =
            if (!isLandscapePda && networkSubTab == 0) View.VISIBLE else View.GONE
        buildDialogChips(z, n)
    }

    val dmHeaderBox = netBodyBox.findViewWithTag<LinearLayout>("dm_header_box")
    if (!isTyping) {
        dmHeaderBox?.removeAllViews()
    }
    chatListBox.removeAllViews()
    netInputBar.visibility = if (networkSubTab == 0) View.VISIBLE else View.GONE

    if (networkSubTab == 0) {
        val newHint = if (chatPeerPubOrAll == "ALL") "В канал ($roomTitle)..." else "Лично для $chatPeerTitle..."
        if (etChatInput.hint?.toString() != newHint && radio?.isRecording != true) {
            etChatInput.hint = newHint
        }
        if (!isTyping && chatPeerPubOrAll != "ALL") {
            val peerContact = z.contacts[chatPeerPubOrAll.lowercase(Locale.US)]
            if (peerContact != null && dmHeaderBox != null) {
                val dmBar = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = pdaBox("#1D2A24", "#7FB069", 4); setPadding(dp(8), dp(5), dp(8), dp(5))
                }
                dmBar.addView(TextView(this).apply {
                    text = "🔒 ЛС: $chatPeerTitle"; setTextColor(Color.parseColor("#7FB069"))
                    textSize = 11f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                dmBar.addView(Button(this).apply {
                    text = "💸 RU"; textSize = 9.5f; minHeight = 0; minimumHeight = 0
                    setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#CFAF70", "#CFAF70", true, 6)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    setOnClickListener { showTransferRuDialog(peerContact) }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) })
                dmBar.addView(Button(this).apply {
                    text = "🧹"; textSize = 10f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                    setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#3C4844", 4)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    setOnClickListener {
                        AlertDialog.Builder(this@refreshNetworkTab)
                            .setTitle("Очистка ЛС")
                            .setMessage("Удалить историю переписки с $chatPeerTitle у себя?")
                            .setPositiveButton("Очистить") { _, _ ->
                                lastRenderedNetFingerprint = ""
                                z.clearDmHistory(peerContact.pubHex)
                                chatPeerPubOrAll = "ALL"
                                activeChannelCode = NostrZoneClient.PUBLIC_ROOM
                                refreshAllPdaUi()
                            }
                            .setNegativeButton("Отмена", null)
                            .show()
                    }
                })
                dmHeaderBox.addView(dmBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })
            }
        } else if (!isTyping && dmHeaderBox != null) {
            val isPub = (activeChannelCode == NostrZoneClient.PUBLIC_ROOM)
            val sndOn = radio?.isRoomSoundEnabled(activeChannelCode) != false
            val vocOn = radio?.isRoomVoiceEnabled(activeChannelCode) != false
            val tapOn = radio?.tapToTalkMode != false
            val chBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = pdaBox(if (isPub) "#181E1C" else "#222018", if (isPub) "#3C4844" else "#CFAF70", 4); setPadding(dp(8), dp(4), dp(8), dp(4)) }
            chBar.addView(TextView(this).apply { text = when { isPub -> "📡 ОБЩИЙ ЭФИР"; activeChannelCode.equals("GAME_MAIN", true) && chatPeerPubOrAll == "ALL" -> "🎮 ЭФИР ИГРЫ [${n?.gameKey ?: ""}]"; else -> "🔒 $roomTitle" }; setTextColor(Color.parseColor(if (isPub) "#86948E" else "#CFAF70")); textSize = 10f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD) }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            chBar.addView(Button(this).apply { text = if (sndOn) "🔊" else "🔇"; textSize = 10f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setTextColor(Color.parseColor(if (sndOn) "#101413" else "#DCE3DF")); background = pdaBox(if (sndOn) "#7FB069" else "#252E2B", "#3C4844", 4); setPadding(dp(7), dp(3), dp(7), dp(3)); setOnClickListener { radio?.toggleRoomSound(activeChannelCode); lastRenderedNetFingerprint = ""; refreshNetworkTab() } }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(3) })
            chBar.addView(Button(this).apply { text = if (vocOn) "🎙 АВТО" else "🎙 ВЫКЛ"; textSize = 9.5f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setTextColor(Color.parseColor(if (vocOn) "#101413" else "#DCE3DF")); background = pdaBox(if (vocOn) "#7FB069" else "#252E2B", "#3C4844", 4); setPadding(dp(7), dp(3), dp(7), dp(3)); setOnClickListener { radio?.toggleRoomVoice(activeChannelCode); lastRenderedNetFingerprint = ""; refreshNetworkTab() } }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(3) })
            chBar.addView(Button(this).apply { text = if (tapOn) "КЛИК" else "PTT"; textSize = 9.5f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setTextColor(Color.parseColor("#CFAF70")); background = pdaBox("#252E2B", "#CFAF70", 4); setPadding(dp(7), dp(3), dp(7), dp(3)); setOnClickListener { radio?.let { it.tapToTalkMode = !it.tapToTalkMode }; lastRenderedNetFingerprint = ""; refreshNetworkTab() } }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = if (isPub) 0 else dp(3) })
            if (!isPub) {
                chBar.addView(Button(this).apply { text = "➕"; textSize = 10f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setTextColor(Color.parseColor("#101413")); background = pdaBox("#7FB069", "#7FB069", 4); setPadding(dp(7), dp(3), dp(7), dp(3)); setOnClickListener { showInviteToChannelDialog(activeChannelCode, roomTitle) } }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(3) })
                chBar.addView(Button(this).apply { text = "⚙"; textSize = 10f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0; setTextColor(Color.parseColor("#DCE3DF")); background = pdaBox("#252E2B", "#3C4844", 4); setPadding(dp(7), dp(3), dp(7), dp(3)); setOnClickListener { showChannelManageDialog(activeChannelCode) } })
            }
            dmHeaderBox.addView(chBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })
        }

        val msgs = z.chatHistory.filter { m ->
            if (chatPeerPubOrAll == "ALL") {
                m.recipient == "ALL" && m.room.equals(activeChannelCode, true)
            } else {
                (m.isOutgoing && m.recipient.equals(chatPeerPubOrAll, true)) ||
                    (!m.isOutgoing && m.senderPubHex.equals(chatPeerPubOrAll, true) && m.recipient != "ALL")
            }
        }
        for (m in msgs) {
            val fac = Faction.fromId(m.factionId)
            val borderCol = when {
                m.isAdmin -> "#6E5D3B"
                chatPeerPubOrAll != "ALL" -> "#3B5E4D"
                else -> "#3C4844"
            }
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = pdaBox(if (m.isOutgoing) "#1E3229" else "#181E1C", borderCol, 6)
                setPadding(dp(9), dp(6), dp(9), dp(6))
                setOnLongClickListener {
                    showChatMessageModDialog(m)
                    true
                }
            }
            val isTgMsg = m.senderCall.startsWith("TG:")
            val admTag = if (m.isAdmin && !isTgMsg) " [ШТАБ]" else ""
            val shortTag = if (!isTgMsg && m.senderPubHex.length >= 4) " #${m.senderPubHex.takeLast(4).uppercase(Locale.US)}" else ""
            card.addView(TextView(this).apply {
                text = "${m.senderCall}$shortTag [${fac.title}]$admTag • ${m.timeStr}"
                setTextColor(Color.parseColor(if (m.isAdmin && !isTgMsg) "#CFAF70" else fac.colorHex))
                textSize = 10.5f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            })
            if (m.inviteRoomCode.isNotEmpty()) {
                val invLabel = m.inviteRoomAlias.ifBlank { m.inviteRoomCode }
                card.addView(TextView(this).apply {
                    text = "📡 Приглашение в закрытый канал: $invLabel (${m.inviteRoomCode})"
                    setTextColor(Color.parseColor("#CFAF70")); textSize = 12f; typeface = Typeface.MONOSPACE
                    setPadding(0, dp(3), 0, dp(5))
                })
                card.addView(Button(this).apply {
                    text = "📡 ПОДКЛЮЧИТЬСЯ К КАНАЛУ"; textSize = 10f; minHeight = 0; minimumHeight = 0
                    setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#7FB069", "#7FB069", true, 7)
                    setPadding(dp(11), dp(6), dp(11), dp(6))
                    setOnClickListener {
                        val res = n?.joinOrCreateChannel(m.inviteRoomCode, m.inviteRoomAlias) ?: -1
                        if (res == -1) {
                            Toast.makeText(this@refreshNetworkTab, "Достигнут лимит (5 закрытых каналов)", Toast.LENGTH_SHORT).show()
                        } else {
                            lastRenderedNetFingerprint = ""
                            activeChannelCode = m.inviteRoomCode
                            chatPeerPubOrAll = "ALL"
                            refreshAllPdaUi()
                        }
                    }
                })
            } else if (m.voiceB64.isNotEmpty()) {
                val isPlayingThis = (radio?.playingMsgId == m.id)
                val isPausedThis = isPlayingThis && (radio?.isPaused == true)
                val playerRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = pdaBox("#141917", "#3C4844", 5)
                    setPadding(dp(6), dp(4), dp(8), dp(4))
                }
                val btnPlayPause = Button(this).apply {
                    text = if (isPlayingThis && !isPausedThis) "⏸" else "▶"
                    textSize = 11f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                    setTextColor(Color.parseColor("#101413"))
                    background = pdaParallelogram("#7FB069", "#7FB069", true, 5)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    setOnClickListener {
                        lastRenderedNetFingerprint = ""
                        radio?.togglePlayBase64(m.id, m.voiceB64)
                        refreshNetworkTab()
                    }
                }
                val seekBar = android.widget.SeekBar(this).apply {
                    max = 100
                    progress = 0
                    isEnabled = isPlayingThis
                    setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                            if (fromUser && radio?.playingMsgId == m.id) {
                                val (_, dur) = radio?.getPlaybackProgress() ?: (0 to 0)
                                if (dur > 0) radio?.seekTo((dur * p) / 100)
                            }
                        }
                        override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
                        override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
                    })
                }
                val tvDur = TextView(this).apply {
                    text = "0:00 / 0:0${m.voiceSec}"
                    setTextColor(Color.parseColor("#86948E"))
                    textSize = 10f; typeface = Typeface.MONOSPACE
                }
                if (isPlayingThis) {
                    val h = Handler(Looper.getMainLooper())
                    val tick = object : Runnable {
                        override fun run() {
                            if (radio?.playingMsgId == m.id) {
                                val (posMs, durMs) = radio?.getPlaybackProgress() ?: (0 to 1)
                                seekBar.progress = ((posMs * 100L) / durMs.coerceAtLeast(1)).toInt().coerceIn(0, 100)
                                val curS = posMs / 1000
                                val totS = (durMs / 1000).coerceAtLeast(m.voiceSec)
                                tvDur.text = String.format(Locale.US, "%d:%02d / %d:%02d", curS / 60, curS % 60, totS / 60, totS % 60)
                                h.postDelayed(this, 200L)
                            }
                        }
                    }
                    h.post(tick)
                }
                playerRow.addView(btnPlayPause, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
                playerRow.addView(seekBar, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
                playerRow.addView(tvDur)
                card.addView(playerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
            } else {
                card.addView(TextView(this).apply {
                    text = m.text; setTextColor(Color.parseColor("#DCE3DF"))
                    textSize = 13f; typeface = Typeface.MONOSPACE; setPadding(0, dp(2), 0, 0)
                    autoLinkMask = android.text.util.Linkify.WEB_URLS
                    linksClickable = true
                    setLinkTextColor(Color.parseColor("#7FB069"))
                    movementMethod = android.text.method.LinkMovementMethod.getInstance()
                    setTextIsSelectable(true)
                })
            }
            if (m.lat != null && m.lon != null) {
                card.addView(TextView(this).apply {
                    text = String.format(Locale.US, "📍 %.5f, %.5f", m.lat, m.lon)
                    setTextColor(Color.parseColor("#7FB069")); textSize = 10f; typeface = Typeface.MONOSPACE
                    setOnClickListener {
                        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${m.lat},${m.lon}?q=${m.lat},${m.lon}"))) } catch (_: Exception) { }
                    }
                })
            }
            chatListBox.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })
        }
        if (wasAtBottom) {
            chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
        } else {
            chatScroll.post { chatScroll.scrollTo(0, prevScrollY) }
        }
    } else if (networkSubTab == 1) {
        for (item in z.newsFeed) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = pdaBox("#181E1C", if (item.isAdminEvent) "#6E5D3B" else "#3C4844", 6)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            card.addView(TextView(this).apply {
                text = "[${item.timeStr}] ${item.author}: ${item.title}"
                setTextColor(Color.parseColor(if (item.isAdminEvent) "#CFAF70" else "#7FB069"))
                textSize = 11.5f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            })
            card.addView(TextView(this).apply {
                text = item.body; setTextColor(Color.parseColor("#DCE3DF"))
                textSize = 12.5f; typeface = Typeface.MONOSPACE; setPadding(0, dp(3), 0, 0)
                autoLinkMask = android.text.util.Linkify.WEB_URLS
                linksClickable = true
                setLinkTextColor(Color.parseColor("#7FB069"))
                movementMethod = android.text.method.LinkMovementMethod.getInstance()
                setTextIsSelectable(true)
            })
            chatListBox.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
    } else {
        val topTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(6)) }
        topTools.addView(Button(this).apply {
            text = "🧹 УБРАТЬ ОФЛАЙН (>1 ЧАСА)"; textSize = 10f; minHeight = 0; minimumHeight = 0
            setTextColor(Color.parseColor("#CFAF70")); background = pdaBox("#181E1C", "#3C4844", 5)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                lastRenderedNetFingerprint = ""
                z.pruneOldContacts(3_600_000L)
                Toast.makeText(this@refreshNetworkTab, "Старые контакты очищены", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        chatListBox.addView(topTools)

        val now = System.currentTimeMillis()
        for (c in z.contacts.values.filter { z.isPeerVisible(it) && !it.callsign.equals("ШТАБ ЗОНЫ", true) }.sortedByDescending { it.lastSeenMs }) {
            val fac = Faction.fromId(c.factionId)
            val ageMin = ((now - c.lastSeenMs) / 60_000L).coerceAtLeast(0L)
            val isOnline = ageMin < 5L
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = pdaBox("#181E1C", if (isOnline) "#3C4844" else "#232A28", 6)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            val topInfo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val initials = c.callsign.take(2).uppercase(Locale.US)
            topInfo.addView(TextView(this).apply {
                text = initials; gravity = Gravity.CENTER
                setTextColor(Color.parseColor(fac.colorHex)); textSize = 12f
                typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
                background = pdaBox("#121615", fac.colorHex, 4)
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(8) })

            val infoCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val shortTag = c.pubHex.takeLast(4).uppercase(Locale.US)
            infoCol.addView(TextView(this).apply {
                text = "${c.callsign} #$shortTag [${fac.title}]"
                setTextColor(Color.parseColor(fac.colorHex)); textSize = 12f
                typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            })
            val distStr = if (z.hasGps && c.lat != null && c.lon != null) {
                val d = z.distanceMeters(z.myLat, z.myLon, c.lat!!, c.lon!!)
                if (d >= 1000f) String.format(Locale.US, " • %.1f км", d / 1000f) else " • ${d.toInt()} м"
            } else ""
            val seenStr = when {
                ageMin < 5L -> StalkerStatus.fromId(c.statusId).label
                ageMin < 60L -> "🟡 Был $ageMin мин назад"
                else -> "⚫ Офлайн (${ageMin / 60L} ч назад)"
            }
            infoCol.addView(TextView(this).apply {
                text = "$seenStr$distStr"
                setTextColor(Color.parseColor("#86948E")); textSize = 10.5f; typeface = Typeface.MONOSPACE
            })
            topInfo.addView(infoCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            topInfo.addView(Button(this).apply {
                text = "🗑"; textSize = 11f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
                setTextColor(Color.parseColor("#86948E")); background = pdaBox("#121615", "#3C4844", 4)
                setPadding(dp(7), dp(5), dp(7), dp(5))
                setOnClickListener { lastRenderedNetFingerprint = ""; z.removeContact(c.pubHex) }
            })
            card.addView(topInfo)

            val unreadTag = if (c.unreadCount > 0) " (+${c.unreadCount})" else ""
            val actRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
            actRow.addView(Button(this).apply {
                text = "💬 ЛС$unreadTag"; textSize = 10f; minHeight = 0; minimumHeight = 0
                setTextColor(Color.parseColor("#101413"))
                background = pdaParallelogram(if (c.unreadCount > 0) "#FFA726" else "#7FB069", "#7FB069", true, 7)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener {
                    lastRenderedNetFingerprint = ""
                    c.unreadCount = 0; z.saveContacts()
                    chatPeerPubOrAll = c.pubHex; chatPeerTitle = c.callsign; networkSubTab = 0
                    refreshAllPdaUi()
                }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
            actRow.addView(Button(this).apply {
                text = "💸 ПЕРЕВОД"; textSize = 10f; minHeight = 0; minimumHeight = 0
                setTextColor(Color.parseColor("#101413")); background = pdaParallelogram("#CFAF70", "#CFAF70", true, 7)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { showTransferRuDialog(c) }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
            actRow.addView(Button(this).apply {
                text = "⚡ ВЗЛОМ"; textSize = 10f; minHeight = 0; minimumHeight = 0
                setTextColor(Color.WHITE); background = pdaParallelogram("#B71C1C", "#EF5350", true, 7)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { z.startHackAttempt(c) }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            card.addView(actRow)
            chatListBox.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
    }
}

private fun MainActivity.showJoinOrCreateChannelDialog() {
    val n = nostr ?: return
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
    val etCode = EditText(this).apply { hint = "Частота / Код канала (напр. DOLG-1)" }
    val etAlias = EditText(this).apply { hint = "Название-ярлык у себя (необязательно)" }
    box.addView(etCode); box.addView(etAlias)
    AlertDialog.Builder(this).setTitle("📡 Создать / Войти в канал (AES-256)").setView(box)
        .setPositiveButton("Подключить") { _, _ ->
            val code = etCode.text.toString().trim().uppercase(Locale.US)
            if (code.isEmpty()) return@setPositiveButton
            val res = n.joinOrCreateChannel(code, etAlias.text.toString())
            if (res == -1) {
                Toast.makeText(this, "Лимит: максимум ${NostrZoneClient.MAX_PRIVATE_CHANNELS} закрытых каналов", Toast.LENGTH_SHORT).show()
            } else {
                activeChannelCode = code; chatPeerPubOrAll = "ALL"; refreshAllPdaUi()
            }
        }.setNegativeButton("Отмена", null).show()
}

private fun MainActivity.showInviteToChannelDialog(code: String, alias: String) {
    val z = zone ?: return
    val peers = z.contacts.values.filter { !it.callsign.equals("BRIDGE", true) }.sortedByDescending { it.lastSeenMs }
    if (peers.isEmpty()) { Toast.makeText(this, "Список контактов пуст", Toast.LENGTH_SHORT).show(); return }
    val names = peers.map { "${it.callsign} [${Faction.fromId(it.factionId).title}]" }.toTypedArray()
    AlertDialog.Builder(this).setTitle("➕ Пригласить в «$alias»").setItems(names) { _, which ->
        val p = peers[which]
        if (z.sendChannelInvite(p.pubHex, code, alias)) Toast.makeText(this, "Приглашение отправлено для ${p.callsign}", Toast.LENGTH_SHORT).show()
    }.setNegativeButton("Отмена", null).show()
}

private fun MainActivity.showChannelManageDialog(code: String) {
    val n = nostr ?: return; val z = zone ?: return
    val curTitle = n.getChannelDisplayTitle(code)
    val items = arrayOf("✏️ Переименовать ярлык у себя", "🧹 Очистить историю канала", "🚪 Покинуть и удалить канал")
    AlertDialog.Builder(this).setTitle("Канал: $curTitle [$code]").setItems(items) { _, which ->
        when (which) {
            0 -> {
                val inp = EditText(this).apply { setText(curTitle); hint = "Новое название" }
                AlertDialog.Builder(this).setTitle("Ярлык канала").setView(inp)
                    .setPositiveButton("Сохранить") { _, _ -> n.renameChannelAlias(code, inp.text.toString()); refreshAllPdaUi() }
                    .setNegativeButton("Отмена", null).show()
            }
            1 -> { z.clearChannelHistory(code); refreshAllPdaUi() }
            2 -> {
                n.leaveChannel(code)
                if (activeChannelCode == code) activeChannelCode = NostrZoneClient.PUBLIC_ROOM
                refreshAllPdaUi()
            }
        }
    }.setNegativeButton("Закрыть", null).show()
}

private fun MainActivity.showTransferRuDialog(target: StalkerContact) {
    val z = zone ?: return
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
    val etAmt = EditText(this).apply { hint = "Сумма RU (доступно: ${z.pocketBalanceRu})"; inputType = InputType.TYPE_CLASS_NUMBER }
    val etReason = EditText(this).apply { hint = "Комментарий (напр. За инфу)" }
    box.addView(etAmt); box.addView(etReason)
    AlertDialog.Builder(this).setTitle("💸 Перевод для ${target.callsign}").setView(box)
        .setPositiveButton("Перевести") { _, _ ->
            val amt = etAmt.text.toString().toIntOrNull() ?: 0
            if (amt > 0) z.sendMoneyTransfer(target.pubHex, target.callsign, amt, etReason.text.toString().trim())
            else Toast.makeText(this, "Некорректная сумма", Toast.LENGTH_SHORT).show()
        }.setNegativeButton("Отмена", null).show()
}

private fun MainActivity.showChatMessageModDialog(m: ZoneEngine.ChatEntry) {
    val z = zone ?: return
    val n = nostr ?: return
    val isAdm = n.isLocalUserAdmin()
    val targetPub = m.senderPubHex.trim().lowercase(Locale.US)
    val isSelf = targetPub == n.pubKeyHex

    val items = mutableListOf<String>()
    val actions = mutableListOf<() -> Unit>()

    if (isAdm) {
        items.add("🗑 Удалить это сообщение у всех")
        actions.add { z.adminDeleteMessage(m.id) }

        if (!isSelf && targetPub.length == 64 && !n.isMasterAdminPubKey(targetPub)) {
            items.add("🚫 Забанить ${m.senderCall} и очистить его спам")
            actions.add {
                val inp = EditText(this).apply { hint = "Причина блокировки (необязательно)" }
                AlertDialog.Builder(this)
                    .setTitle("Бан сталкера ${m.senderCall}")
                    .setView(inp)
                    .setPositiveButton("Забанить") { _, _ ->
                        val reason = inp.text.toString().trim().ifEmpty { "Нарушение правил эфира" }
                        z.adminBanUser(targetPub, m.senderCall, reason)
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
            if (!n.isAdminPubKey(targetPub)) {
                items.add("⭐ Назначить ${m.senderCall} администратором")
                actions.add { z.adminSetModerator(targetPub, m.senderCall, true) }
            }
        }
    }

    if (!isSelf && targetPub.length == 64) {
        items.add("🔇 Скрыть сообщения от ${m.senderCall} у себя")
        actions.add {
            z.localMutedPubs.add(targetPub)
            z.purgeUserContent(targetPub)
            Toast.makeText(this, "${m.senderCall} скрыт в вашем КПК", Toast.LENGTH_SHORT).show()
            refreshAllPdaUi()
        }
    }

    if (items.isEmpty()) return
    AlertDialog.Builder(this)
        .setTitle("Модерация: ${m.senderCall}")
        .setItems(items.toTypedArray()) { _, which -> actions[which].invoke() }
        .setNegativeButton("Закрыть", null)
        .show()
}
