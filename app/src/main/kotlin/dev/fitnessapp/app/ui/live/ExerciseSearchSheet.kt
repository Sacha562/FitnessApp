package dev.fitnessapp.app.ui.live

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.fitnessapp.app.ui.common.FitTextField
import dev.fitnessapp.app.ui.common.TileDivider
import dev.fitnessapp.app.ui.theme.Fit

/** One search result: the exercise's [slug] as the list key, its name and the line under it. */
data class ExerciseRow(val slug: String, val name: String, val detail: String)

/**
 * The search sheet of Add exercise and of a swap's "Search catalog" (UX 16.6, D163). It opens at full height and has no
 * half-height stop: the results fill the space down to the keyboard, a drag scrolls them at once, the search field
 * keeps its place whatever the number of results, and one back closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseSearchSheet(
    title: String, placeholder: String, query: String, onQuery: (String) -> Unit, rows: List<ExerciseRow>,
    onDismiss: () -> Unit, onPick: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight().padding(start = 16.dp, end = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            FitTextField(
                value = query, onValueChange = onQuery, placeholder = placeholder,
                singleLine = true, leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Fit.Muted) }, modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(rows, key = { it.slug }) { row ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onPick(row.slug) }.padding(horizontal = 8.dp, vertical = 12.dp)) {
                        Text(row.name, style = MaterialTheme.typography.titleMedium)
                        Text(row.detail, style = MaterialTheme.typography.bodySmall, color = Fit.Muted)
                    }
                    TileDivider()
                }
            }
        }
    }
}
