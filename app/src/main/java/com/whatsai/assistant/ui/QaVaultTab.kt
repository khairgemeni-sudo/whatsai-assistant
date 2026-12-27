package com.whatsai.assistant.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatsai.assistant.data.AiAgentProfile
import com.whatsai.assistant.data.QaVaultDatabase
import com.whatsai.assistant.data.SavedQaItem
import com.whatsai.assistant.ui.components.NeumorphicSoftCard
import com.whatsai.assistant.ui.components.SCurveTopSheetShape
import com.whatsai.assistant.ui.theme.BrandEmerald
import com.whatsai.assistant.ui.theme.BrandRose
import com.whatsai.assistant.ui.theme.InkPrimary
import com.whatsai.assistant.ui.theme.InkSecondary
import com.whatsai.assistant.ui.theme.LavenderHighlight
import com.whatsai.assistant.ui.theme.LavenderSheetTop
import com.whatsai.assistant.ui.theme.LavenderSurface
import com.whatsai.assistant.ui.theme.NavyDeep
import com.whatsai.assistant.ui.theme.NavyTop
import com.whatsai.assistant.ui.theme.PeriwinkleBright
import com.whatsai.assistant.ui.theme.PeriwinkleGlow
import com.whatsai.assistant.ui.theme.TextMutedOnNavy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Q&A Vault Tab redesigned to match the RIGHT SCREEN of the uploaded UI mockup:
 * - Soft Lavender-Ice Neumorphic Upper Sheet with "Recents" header, backup pills, search, and soft Q&A cards.
 * - Curved Dark Midnight Indigo Bottom Wave Zone with vertical capsule date pills (`15 AUG`, `14`, `13`, `12`, `11`)
 *   to filter saved questions by recent days or view All!
 */
@Composable
fun QaVaultTab(
    agents: List<AiAgentProfile>,
    vaultDb: QaVaultDatabase
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val allItems by vaultDb.qaListFlow.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var filterAgentId by remember { mutableStateOf("ALL") }
    // -1 = All Days, 0 = Today, 1 = Yesterday, 2..4 = Previous days
    var selectedDayOffset by remember { mutableIntStateOf(-1) }

    val recentDatePills = remember {
        val dayFmt = SimpleDateFormat("dd", Locale.US)
        val monthFmt = SimpleDateFormat("MMM", Locale.US)
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        (0..4).map { offset ->
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -offset) }
            Triple(
                offset,
                dayFmt.format(cal.time) to monthFmt.format(cal.time).uppercase(Locale.US),
                keyFmt.format(cal.time)
            )
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val json = vaultDb.exportVaultToJson(agents)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }
                Toast.makeText(context, "تم حفظ نسخة الأسئلة والإجابات بنجاح لنقلها لأي جهاز!", Toast.LENGTH_LONG).show()
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                    }
                    val count = vaultDb.importVaultFromJson(json)
                    Toast.makeText(context, "تم استرجاع $count سؤال وإجابة بنجاح!", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, "ملف النسخة الاحتياطية غير صالح", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val keyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val selectedDateKey = recentDatePills.firstOrNull { it.first == selectedDayOffset }?.third

    val filtered = remember(allItems, searchQuery, filterAgentId, selectedDateKey) {
        allItems.filter { item ->
            val matchesAgent = filterAgentId == "ALL" || item.agentId == filterAgentId
            val matchesSearch = searchQuery.isBlank() ||
                item.questionText.contains(searchQuery, ignoreCase = true) ||
                item.correctAnswer.contains(searchQuery, ignoreCase = true) ||
                item.imageSource.contains(searchQuery, ignoreCase = true)
            val matchesDay = selectedDateKey == null ||
                keyFmt.format(item.createdAtEpochMs) == selectedDateKey
            matchesAgent && matchesSearch && matchesDay
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LavenderSheetTop)
    ) {
        // =====================================================================
        // 1. SOFT LAVENDER-ICE UPPER ZONE ("Recents" + Backup + Search + Cards)
        // =====================================================================
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // "Recents" Header Row matching the Right Screen of the uploaded UI!
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.AccessTime,
                        contentDescription = null,
                        tint = InkSecondary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "أحدث الأسئلة المحفوظة (${filtered.size})",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = InkPrimary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { exportLauncher.launch("whatsai_questions_backup.json") },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.CloudUpload,
                            contentDescription = "تصدير",
                            tint = PeriwinkleGlow,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.CloudDownload,
                            contentDescription = "استيراد",
                            tint = InkSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                val json = vaultDb.exportVaultToJson(agents)
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "WhatsAI Questions & Answers Backup")
                                    putExtra(Intent.EXTRA_TEXT, json)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "مشاركة سجل الأسئلة والإجابات"))
                            }
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Share,
                            contentDescription = "مشاركة",
                            tint = InkSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("ابحث في الأسئلة أو الإجابات أو المصدر...", fontSize = 12.5.sp) },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                FilterChip(
                    selected = filterAgentId == "ALL",
                    onClick = { filterAgentId = "ALL" },
                    label = { Text("الكل (${allItems.size})", fontSize = 11.sp) }
                )
                agents.forEach { agent ->
                    val count = allItems.count { it.agentId == agent.id }
                    FilterChip(
                        selected = filterAgentId == agent.id,
                        onClick = { filterAgentId = agent.id },
                        label = { Text("${agent.name.substringBefore(" (")} ($count)", fontSize = 11.sp) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                NeumorphicSoftCard {
                    Text(
                        text = "لا توجد أسئلة مطابقة لهذا الفلتر بعد. بمجرد تصوير أي سؤال بالكاميرا أو استلامه في واتساب أثناء تشغيل المساعد، سيُحفظ هنا (السؤال + الإجابة الصحيحة) تلقائياً.",
                        fontSize = 13.sp,
                        color = InkSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { exportLauncher.launch("whatsai_questions_backup.json") },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("تصدير نسخة", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("استيراد نسخة", fontSize = 12.sp)
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { qa ->
                        QaRecordCard(
                            item = qa,
                            onCopy = {
                                val formatted = "❓ السؤال:\n${qa.questionText}\n\n✅ الإجابة الصحيحة:\n${qa.correctAnswer}"
                                clipboard.setText(AnnotatedString(formatted))
                                Toast.makeText(context, "تم نسخ السؤال والإجابة الصحيحة", Toast.LENGTH_SHORT).show()
                            },
                            onDelete = {
                                scope.launch { vaultDb.deleteQa(qa.id) }
                            }
                        )
                    }
                }
            }
        }

        // =====================================================================
        // 2. CURVED MIDNIGHT INDIGO BOTTOM WAVE + VERTICAL CAPSULE DATE PILLS
        // (Exact match to the bottom dark wave `15 AUG | 14 | 13 | 12 | 11`!)
        // =====================================================================
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SCurveTopSheetShape)
                .background(
                    Brush.verticalGradient(
                        listOf(NavyTop, NavyDeep, Color(0xFF0E1128))
                    )
                )
                .padding(top = 34.dp, bottom = 12.dp, start = 18.dp, end = 18.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth()
            ) {
                // "All" Capsule Pill
                DateCapsulePill(
                    dayText = "الكل",
                    monthText = "${allItems.size}",
                    isSelected = selectedDayOffset == -1,
                    onClick = { selectedDayOffset = -1 }
                )

                recentDatePills.forEach { (offset, dayAndMonth, _) ->
                    DateCapsulePill(
                        dayText = dayAndMonth.first,
                        monthText = dayAndMonth.second,
                        isSelected = selectedDayOffset == offset,
                        onClick = {
                            selectedDayOffset = if (selectedDayOffset == offset) -1 else offset
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DateCapsulePill(
    dayText: String,
    monthText: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
        modifier = Modifier
            .width(46.dp)
            .height(if (isSelected) 78.dp else 64.dp)
            .shadow(
                elevation = if (isSelected) 12.dp else 4.dp,
                shape = RoundedCornerShape(23.dp),
                ambientColor = if (isSelected) PeriwinkleGlow else Color.Black,
                spotColor = if (isSelected) PeriwinkleBright else Color.Black
            )
            .clip(RoundedCornerShape(23.dp))
            .background(
                if (isSelected) {
                    Brush.verticalGradient(
                        listOf(Color(0xFF838FFF), Color(0xFF5562E8))
                    )
                } else {
                    Brush.verticalGradient(
                        listOf(Color(0xFF283061), Color(0xFF1A2046))
                    )
                }
            )
            .border(
                width = 1.dp,
                color = if (isSelected) Color.White.copy(alpha = 0.65f)
                else PeriwinkleGlow.copy(alpha = 0.22f),
                shape = RoundedCornerShape(23.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = dayText,
            color = Color.White,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.ExtraBold
        )
        if (isSelected) {
            Text(
                text = monthText,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold
            )
        } else {
            Spacer(modifier = Modifier.height(2.dp))
            Icon(
                imageVector = Icons.Default.GridView,
                contentDescription = null,
                tint = TextMutedOnNavy.copy(alpha = 0.5f),
                modifier = Modifier.size(10.dp)
            )
        }
    }
}

@Composable
private fun QaRecordCard(
    item: SavedQaItem,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    NeumorphicSoftCard(cornerRadius = 22.dp) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "🤖 ${item.agentName} (${item.modelName}) • 📸 ${item.imageSource}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = PeriwinkleGlow
                )
                Text(
                    text = "${item.timestampLabel} • ${item.tokensUsed} توكن",
                    fontSize = 11.sp,
                    color = InkSecondary
                )
            }

            Row {
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = "نسخ",
                        tint = PeriwinkleGlow,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "حذف",
                        tint = BrandRose,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(LavenderSurface.copy(alpha = 0.75f))
                .border(1.dp, LavenderHighlight, RoundedCornerShape(14.dp))
                .padding(10.dp)
        ) {
            Text(
                text = "❓ السؤال المستخرج:",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = InkSecondary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.questionText,
                fontSize = 13.5.sp,
                color = InkPrimary
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(BrandEmerald.copy(alpha = 0.12f))
                .border(1.dp, BrandEmerald.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .padding(10.dp)
        ) {
            Text(
                text = "✅ الإجابة الصحيحة:",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = BrandEmerald
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = item.correctAnswer,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = InkPrimary
            )
        }
    }
}
