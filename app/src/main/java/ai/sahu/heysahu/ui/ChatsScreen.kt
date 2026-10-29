package ai.sahu.heysahu.ui

import ai.sahu.heysahu.memory.ConversationTurn
import ai.sahu.heysahu.memory.MemoryStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

/** "Chats" tab: past conversations grouped by day, newest day first. Read-only. */
@Composable
fun ChatsScreen() {
    val context = LocalContext.current
    val store = remember { MemoryStore.get(context) }
    val turns by store.turns.collectAsState(initial = null)
    val days = remember(turns) {
        turns.orEmpty()
            .groupBy { Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).toLocalDate() }
            .toSortedMap(compareByDescending { it })
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            Text("Chats", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            when {
                turns == null -> Unit
                days.isEmpty() -> Empty("No conversations yet.\nTap the mic and say hello.")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
                    days.forEach { (day, dayTurns) ->
                        item(key = day.toEpochDay()) {
                            Text(dayLabel(day), color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(dayTurns, key = { it.id }) { TurnRow(it) }
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TurnRow(turn: ConversationTurn) {
    val time = remember(turn.createdAt) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(turn.createdAt)) }
    Column(Modifier.fillMaxWidth()) {
        Text("You · $time", color = TextDim, fontSize = 12.sp)
        Text(turn.user, color = TextPrimary, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        Text("Sahu", color = TextDim, fontSize = 12.sp)
        Text(turn.assistant, color = TextSecondary, fontSize = 15.sp)
    }
}

private fun dayLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}
