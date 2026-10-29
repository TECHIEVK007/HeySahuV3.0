package ai.sahu.heysahu.ui

import ai.sahu.heysahu.R
import ai.sahu.heysahu.core.PermissionAsk
import ai.sahu.heysahu.safety.Helpline
import ai.sahu.heysahu.safety.Helplines
import androidx.compose.ui.graphics.Color
import ai.sahu.heysahu.tools.ConfirmCard
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** HIGH-risk action awaiting yes / no (say it or tap it). */
@Composable
fun ConfirmCardView(card: ConfirmCard, onAnswer: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardBg)
            .border(1.dp, Cyan.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .padding(18.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Cyan.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(
                    if (card.kind == ConfirmCard.Kind.CALL) rememberVectorPainter(Icons.Outlined.Phone) else painterResource(R.drawable.ic_chat),
                    null, tint = Cyan, modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(card.title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (card.detail.isNotEmpty()) {
                    Text(card.detail, color = TextSecondary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { onAnswer(false) }, modifier = Modifier.weight(1f)) { Text("No", color = TextPrimary) }
            Button(
                onClick = { onAnswer(true) },
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Bg),
                modifier = Modifier.weight(1f),
            ) { Text("Yes") }
        }
        Spacer(Modifier.height(6.dp))
        Text("Or just say “yes” or “no”", color = TextDim, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

/** Crisis support: the helpline with tap-to-dial (opens the dialer; never calls by itself). Stays until closed. */
@Composable
fun CrisisCardView(helpline: Helpline, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardBg)
            .border(1.dp, Color(0xFFF2A7C3).copy(alpha = 0.7f), RoundedCornerShape(20.dp))
            .padding(18.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text("You're not alone", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        if (helpline.number != null) {
            Text("${helpline.name} \u00b7 ${helpline.number} \u00b7 ${helpline.hours}", color = TextSecondary, fontSize = 14.sp)
            Text("Trained counsellors, confidential.", color = TextDim, fontSize = 12.sp)
        } else {
            Text("Please contact your local emergency number or a trusted person.", color = TextSecondary, fontSize = 14.sp)
            Text("findahelpline.com lists free, confidential helplines by country.", color = TextDim, fontSize = 12.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Close", color = TextPrimary) }
            Button(
                onClick = {
                    val intent = helpline.number?.let { Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", it, null)) }
                        ?: Intent(Intent.ACTION_VIEW, Uri.parse(helpline.url ?: Helplines.FIND_A_HELPLINE_URL))
                    runCatching { context.startActivity(intent) }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF2A7C3), contentColor = Bg),
                modifier = Modifier.weight(1f),
            ) { Text(helpline.number?.let { "Call $it" } ?: "Find a helpline") }
        }
    }
}

/** First-use permission for a tool: one-line why, then the system dialog; on denial, a link to Settings. */
@Composable
fun PermissionAskDialog(ask: PermissionAsk, onDone: (granted: Boolean) -> Unit) {
    val context = LocalContext.current
    var denied by remember(ask) { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onDone(true) else denied = true
    }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        containerColor = CardBg,
        title = { Text(if (denied) "Permission needed" else "Allow access?", color = TextPrimary) },
        text = {
            Text(
                if (denied) "Without it Sahu can't do that. ${ask.why.replaceFirstChar { it.uppercase() }} You can allow it in Settings › Permissions."
                else "${ask.why} It stays on this phone.",
                color = TextSecondary,
            )
        },
        confirmButton = {
            if (denied) {
                TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    onDone(false)
                }) { Text("Open settings", color = Cyan) }
            } else {
                TextButton(onClick = { launcher.launch(ask.permission) }) { Text("Allow", color = Cyan) }
            }
        },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text("Not now", color = TextSecondary) } },
    )
}
