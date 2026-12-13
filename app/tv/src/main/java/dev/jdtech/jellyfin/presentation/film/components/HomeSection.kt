package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.film.presentation.home.HomeRow
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.HomeSection
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.ui.components.Direction
import dev.jdtech.jellyfin.ui.components.ItemCard

@Composable
internal fun HomeSection(
    section: HomeSection,
    itemsPadding: PaddingValues,
    onAction: (HomeAction) -> Unit,
    row: HomeRow,
    modifier: Modifier = Modifier,
    fallbackFocusRequester: FocusRequester? = null,
) {
    Column(modifier = modifier) {
        Text(
            text = section.name.asString(),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(itemsPadding),
        )
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.medium))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
            contentPadding = itemsPadding,
            modifier = Modifier.focusRestorer(),
        ) {
            itemsIndexed(section.items, key = { _, item -> item.id }) { index, item ->
                HomeSectionItem(
                    item = item,
                    onAction = onAction,
                    row = row,
                    fallbackFocusRequester = fallbackFocusRequester.takeIf { index == 0 },
                )
            }
        }
    }
}

@Composable
internal fun HomeSectionItem(
    item: FindroidItem,
    onAction: (HomeAction) -> Unit,
    row: HomeRow,
    fallbackFocusRequester: FocusRequester?,
    direction: Direction = Direction.HORIZONTAL,
) {
    val itemFocusRequester = remember { FocusRequester() }
    val focusRequester = fallbackFocusRequester ?: itemFocusRequester
    val playedAction = row.playedActionFor(item)
    val detailsTarget = homeDetailsTarget(item)
    val actions = remember(item.id) { HomeActionsState() }

    LaunchedEffect(actions.visible) {
        if (actions.takeFocusRestoration()) {
            focusRequester.requestFocus()
        }
    }

    ItemCard(
        item = item,
        direction = direction,
        showSeriesName = row == HomeRow.Latest,
        onClick = { onAction(HomeAction.OnItemClick(it, row)) },
        onLongClick =
            if (playedAction != null || detailsTarget != null) {
                { actions.open() }
            } else {
                null
            },
        surfaceModifier = Modifier.focusRequester(focusRequester),
    )

    if (actions.visible) {
        HomeItemActionsDialog(
            item = item,
            onMarkAsPlayed =
                playedAction?.let { action ->
                    {
                        actions.dismiss()
                        onAction(action)
                    }
                },
            onViewDetails =
                detailsTarget?.let {
                    {
                        actions.selectAction()
                        onAction(HomeAction.OnViewDetails(item))
                    }
                },
            onDismissRequest = { actions.dismiss() },
        )
    }
}

internal fun HomeRow.playedActionFor(item: FindroidItem): HomeAction.MarkAsPlayed? =
    when (this) {
        HomeRow.Resume,
        HomeRow.NextUp -> HomeAction.MarkAsPlayed(item.id)
        HomeRow.Suggestions,
        HomeRow.Latest -> null
    }
