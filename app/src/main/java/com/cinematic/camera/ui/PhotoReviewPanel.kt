package com.cinematic.camera.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cinematic.camera.media.PhotoReviewState

@Composable
internal fun PhotoReviewKey(review: PhotoReviewState, open: () -> Unit) {
    when (review) {
        is PhotoReviewState.Ready -> IconButton(onClick = open,
            modifier = Modifier.size(48.dp).semantics { contentDescription = "Review last photo" }) {
            Image(review.original.asImageBitmap(), contentDescription = null,
                modifier = Modifier.size(40.dp).clip(InstrumentShape), contentScale = ContentScale.Crop)
        }
        PhotoReviewState.Preparing -> Box(Modifier.size(48.dp).semantics {
            contentDescription = "Preparing photo review"
            liveRegion = LiveRegionMode.Polite
        }, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(20.dp), color = Amber, strokeWidth = 2.dp)
        }
        PhotoReviewState.Unavailable, PhotoReviewState.Empty -> Unit
    }
}

@Composable
internal fun PhotoReviewPanel(review: PhotoReviewState, dismiss: () -> Unit) {
    val status = when (review) {
        PhotoReviewState.Empty -> "Take a single JPEG to review it here."
        PhotoReviewState.Preparing -> "Preparing the photo preview…"
        PhotoReviewState.Unavailable -> "Couldn't open the photo preview. Check the saved JPEG in your gallery."
        is PhotoReviewState.Ready -> null
    }
    if (status != null) Hint(status, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (review is PhotoReviewState.Ready) {
        val look = review.graded
        var showLook by rememberSaveable(review.uri.toString()) { mutableStateOf(look != null) }
        if (look != null) {
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Key("Original", Modifier.weight(1f).semantics { selected = !showLook }, selected = !showLook) { showLook = false }
                Key("Auto Look", Modifier.weight(1f).semantics { selected = showLook }, selected = showLook) { showLook = true }
            }
            Hint(if (showLook) look.recipe.lookName else "Original JPEG", Paper)
        } else Hint("This photo has too little detail for an automatic look.")
        val displayed = look?.bitmap?.takeIf { showLook } ?: review.original
        Image(displayed.asImageBitmap(), if (displayed === review.original) "Original photo" else "Photo with Auto Look",
            Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * .40f).dp)
                .clip(InstrumentShape).background(Ink), contentScale = ContentScale.Fit)
        if (look != null) Key("Dismiss look", Modifier.fillMaxWidth(), action = dismiss)
    }
}
