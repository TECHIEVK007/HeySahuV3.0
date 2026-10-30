package ai.sahu.heysahu.ui

import ai.sahu.heysahu.memory.MemoryLoadState
import ai.sahu.heysahu.memory.memoryStates
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import ai.sahu.heysahu.memory.FactSource
import ai.sahu.heysahu.memory.MemoryFact
import ai.sahu.heysahu.memory.MemoryStore
import ai.sahu.heysahu.memory.MemoryText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** "You" tab: everything Sahu remembers, on device only. Search, tap to edit, swipe to delete, forget everything. */
@Composable
fun MemoryScreen() {
    val context = LocalContext.current
    val store = remember { MemoryStore.get(context) }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val loading = remember(store, query, retry) { memoryStates(store.facts, query) { store.search(it, limit = 100) } }
    val state by androidx.compose.runtime.key(loading) { loading.collectAsState(initial = MemoryLoadState.Loading) }
    val all = (state as? MemoryLoadState.Ready)?.all
    val facts = (state as? MemoryLoadState.Ready)?.visible.orEmpty()
    var actionError by remember { mutableStateOf<String?>(null) }
    fun action(block: suspend () -> Unit) {
        scope.launch {
            try { block(); actionError = null }
            catch (c: kotlinx.coroutines.CancellationException) { throw c }
            catch (_: Exception) { actionError = "Could not update memories. Please try again." }
        }
    }
    var editing by remember { mutableStateOf<MemoryFact?>(null) }
    var confirmForgetAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Memory", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                if (!all.isNullOrEmpty()) {
                    TextButton(onClick = { confirmForgetAll = true }) { Text("Forget everything", color = Red, fontSize = 13.sp) }
                }
            }
            Text("Saved on this phone. Cloud sharing is controlled in Settings.", color = TextDim, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search memories", color = TextDim) },
                leadingIcon = { Icon(Icons.Outlined.Search, null, tint = TextDim) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Cyan, unfocusedBorderColor = CardOutline,
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary, cursorColor = Cyan,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            actionError?.let { Text(it, color = Red, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state == MemoryLoadState.Loading -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(color = Cyan)
                        Text("Loading memories…", color = TextPrimary)
                    }
                    state == MemoryLoadState.Failed -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("Could not load memories. Your saved data has not been deleted.", color = TextPrimary)
                        TextButton(onClick = { retry++ }) { Text("Retry", color = Cyan) }
                    }
                    facts.isEmpty() -> Empty(
                        if (query.isBlank()) "Nothing remembered yet.\nSay “Remember that …”" else "No memories match “$query”."
                    )
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                        items(facts, key = { it.id }) { fact ->
                            FactRow(fact, onEdit = { editing = fact }, onDelete = { action { store.delete(fact) } })
                        }
                        item { Spacer(Modifier.height(12.dp)) }
                    }
            }
            }
        }
    }

    editing?.let { fact ->
        var text by remember(fact.id) { mutableStateOf(fact.text) }
        AlertDialog(
            onDismissRequest = { editing = null },
            containerColor = CardBg,
            title = { Text("Edit memory", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, minLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary, focusedBorderColor = Cyan),
                )
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    action { store.update(fact.copy(text = text.trim())) }
                    editing = null
                }) { Text("Save", color = Cyan) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel", color = TextSecondary) } },
        )
    }

    if (confirmForgetAll) {
        AlertDialog(
            onDismissRequest = { confirmForgetAll = false },
            containerColor = CardBg,
            title = { Text("Forget everything?", color = TextPrimary) },
            text = { Text("Sahu will delete ${(all?.size ?: 0).let { if (it == 1) "your 1 memory" else "all $it memories" }} from this phone. This can't be undone.", color = TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    action { store.forgetEverything() }
                    confirmForgetAll = false
                }) { Text("Forget everything", color = Red) }
            },
            dismissButton = { TextButton(onClick = { confirmForgetAll = false }) { Text("Cancel", color = TextSecondary) } },
        )
    }
}

@Composable
private fun FactRow(fact: MemoryFact, onEdit: () -> Unit, onDelete: () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) onDelete() },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Red.copy(alpha = 0.25f)).padding(end = 20.dp),
                contentAlignment = Alignment.CenterEnd,
            ) { Icon(Icons.Outlined.Delete, "Delete", tint = Red) }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg)
                .border(1.dp, CardOutline, RoundedCornerShape(14.dp))
                .clickable(onClickLabel = "Edit", onClick = onEdit)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(MemoryText.sentence(fact.text), color = TextPrimary, fontSize = 15.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                (if (fact.source == FactSource.USER_ASKED) "You asked" else "Sahu asked") + " · " +
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(fact.createdAt)),
                color = TextDim, fontSize = 12.sp,
            )
        }
    }
}

@Composable
internal fun Empty(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = TextDim, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}
