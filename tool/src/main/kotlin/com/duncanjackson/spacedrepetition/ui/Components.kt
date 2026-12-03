package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightBottomBarItem
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.lightClickable

@Composable
fun Scaffold(
    title: String,
    onBack: (() -> Unit)?,
    minor: Action? = null,
    main: Action? = null,
    bottomBar: List<LightBottomBarItem?> = emptyList(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors by LightThemeController.colors.collectAsState()
    LightTheme(colors = colors) {
        Column(modifier = Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
            LightTopBar(
                leftButton = onBack?.let { LightBarButton.LightIcon(LightIcons.BACK, onClick = it) },
                center = LightTopBarCenter.Text(title),
            )
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
                content = content,
            )
            if (minor != null || main != null) ActionBar(minor, main) else if (bottomBar.isNotEmpty()) LightBottomBar(items = bottomBar)
        }
    }
}

class Action(val label: String, val onClick: () -> Unit)

/** One large centred action with an optional small grey one on the left, which LightBottomBar cannot lay out. */
@Composable
private fun ActionBar(minor: Action?, main: Action?) {
    Box(modifier = Modifier.fillMaxWidth().height(72.dp).padding(horizontal = 24.dp)) {
        minor?.let {
            LightText(
                text = it.label,
                variant = LightTextVariant.Detail,
                lighten = true,
                modifier = Modifier.align(Alignment.CenterStart).lightClickable(onClick = it.onClick).padding(vertical = 16.dp),
            )
        }
        main?.let {
            LightText(
                text = it.label,
                variant = LightTextVariant.Button,
                modifier = Modifier.align(Alignment.Center).lightClickable(onClick = it.onClick).padding(16.dp),
            )
        }
    }
}

/** A yes/no question that replaces the screen until answered. Back means [no]. */
@Composable
fun Confirm(title: String, question: String, noLabel: String, yesLabel: String, no: () -> Unit, yes: () -> Unit) {
    Scaffold(
        title = title,
        onBack = no,
        bottomBar = listOf(LightBarButton.Text(noLabel, onClick = no), LightBarButton.Text(yesLabel, onClick = yes)),
    ) { Notice(question) }
}

enum class Tier { MAIN, SUB, ACTION }

@Composable
fun MenuRow(label: String, detail: String? = null, tier: Tier = Tier.MAIN, onClick: () -> Unit) {
    val variant = if (tier == Tier.ACTION) LightTextVariant.Paragraph else LightTextVariant.Copy
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .lightClickable(onClick = onClick)
            .padding(start = if (tier == Tier.SUB) 28.dp else 0.dp, top = if (tier == Tier.ACTION) 9.dp else 14.dp, bottom = if (tier == Tier.ACTION) 9.dp else 14.dp),
    ) {
        LightText(
            text = label,
            variant = variant,
            lighten = tier == Tier.ACTION,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (detail != null) LightText(text = detail, variant = variant, lighten = true)
    }
}

@Composable
fun Notice(text: String) {
    LightText(text = text, variant = LightTextVariant.Detail, lighten = true, modifier = Modifier.padding(vertical = 8.dp))
}

/** Why a save was refused, shown just above the action bar. */
@Composable
fun NotSaved(reason: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        LightText(text = "Not saved", variant = LightTextVariant.Detail, lighten = true)
        LightText(text = "Error: $reason", variant = LightTextVariant.Detail, lighten = true)
    }
}
