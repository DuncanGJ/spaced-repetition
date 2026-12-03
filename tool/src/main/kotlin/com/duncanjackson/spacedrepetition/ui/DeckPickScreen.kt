package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Deck
import com.duncanjackson.spacedrepetition.domain.DeckPaths
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen

/** Lists every deck as a tree and returns the id of the one tapped. */
class DeckPickScreen(sealedActivity: SealedLightActivity, private val currentId: Long) :
    SimpleLightScreen<Long>(sealedActivity) {

    @Composable
    override fun Content() {
        val decks by produceState(emptyList<Deck>()) {
            value = DeckPaths.inTreeOrder(SpacedRepetitionGraph.get(lightContext).decks.decks())
        }
        Scaffold(title = "Deck", onBack = { goBack() }) {
            LazyColumn {
                items(decks, key = { it.id }) { deck ->
                    MenuRow(
                        label = DeckPaths.leaf(deck.name),
                        detail = if (deck.id == currentId) "current" else null,
                        tier = if (DeckPaths.parent(deck.name) == null) Tier.MAIN else Tier.SUB,
                    ) { goBack(deck.id) }
                }
            }
        }
    }
}
