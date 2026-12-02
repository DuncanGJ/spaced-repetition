package com.duncanjackson.spacedrepetition.ui

import androidx.compose.runtime.Composable
import com.duncanjackson.spacedrepetition.domain.DefaultNoteTypes
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen

/** Lists the card types and returns the id of the one tapped. */
class NoteTypeScreen(sealedActivity: SealedLightActivity) : SimpleLightScreen<String>(sealedActivity) {

    @Composable
    override fun Content() {
        Scaffold(title = "Add card", onBack = { goBack() }) {
            DefaultNoteTypes.all.forEach { type -> MenuRow(type.name) { goBack(type.id) } }
        }
    }
}
