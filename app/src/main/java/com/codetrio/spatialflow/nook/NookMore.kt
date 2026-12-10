package com.codetrio.spatialflow.nook

import android.app.Application
import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One item in the More tab. [kind] is "letter", "capsule", "wish" or "water". */
data class NookExtra(
    val id: String = "", val by: String = "", val kind: String = "",
    val title: String = "", val text: String = "", val date: String = "",
    val photo: String = "", val opened: Boolean = false, val claimed: Boolean = false,
    val ts: Long = 0L
)

private fun NookViewModel.save(block: suspend (code: String) -> Unit) {
    val code = roomCode.value
    if (code.isBlank() || myId.value.isBlank()) return
    viewModelScope.launch {
        try { block(code) } catch (_: Exception) { toast("Couldn’t save, try again 🥺") }
    }
}

private fun NookViewModel.add(e: NookExtra) = save { NookRepository.put(it, "extras", e.id, e) }

private fun newExtra(by: String, kind: String) =
    NookExtra(UUID.randomUUID().toString(), by, kind, ts = System.currentTimeMillis())

@Composable
private fun Box2(title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalNook.current
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(p.card).border(2.dp, p.line, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun Line(text: String, onClick: () -> Unit = {}) =
    Text(text, color = LocalNook.current.ink, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp))

@Composable
private fun Picture(data: String) {
    val image = remember(data) { NookImages.decodeBase64(data)?.asImageBitmap() }
    if (image != null) Image(image, null, Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height))
}

@Composable
internal fun MoreTab(
    vm: NookViewModel, myId: String, since: String, memories: List<NookMemory>, bottomPad: Dp
) {
    val context = LocalContext.current
    val room by vm.roomCode.collectAsStateWithLifecycle()
    val flow = remember(room) { NookRepository.extras(room).catch { vm.toast("Couldn’t load 🥺") } }
    val all by flow.collectAsStateWithLifecycle(emptyList())
    val date = today()
    var letter by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var capsule by remember { mutableStateOf("") }
    var capsulePhoto by remember { mutableStateOf("") }
    var wish by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf<NookExtra?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.viewModelScope.launch {
            capsulePhoto = withContext(Dispatchers.IO) {
                NookImages.toBase64Jpeg(vm.getApplication<Application>().contentResolver, uri)
            }.orEmpty()
        }
    }

    // Plant: grows one step for every day you both watered it.
    val water = all.filter { it.kind == "water" }
    val together = water.groupBy { it.date }.count { day -> day.value.map { it.by }.distinct().size >= 2 }

    // Milestones, counted the same way as "days together" at the top.
    val format = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val start = runCatching { format.parse(since) }.getOrNull()
    val days = start?.let { Math.round((format.parse(today())!!.time - it.time) / 86_400_000.0).toInt() }
    val isMilestone = days != null && days > 0 && (days % 100 == 0 || since.takeLast(5) == date.takeLast(5))
    LaunchedEffect(isMilestone) { if (isMilestone) vm.celebrate() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = bottomPad + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Box2("Milestones 🎉") {
                if (days == null || days < 0) Line("Set your anniversary at the top first")
                else {
                    val next = Calendar.getInstance().apply {
                        time = start!!
                        do add(Calendar.YEAR, 1) while (format.format(time) < date)
                    }.time
                    val toYear = Math.round((next.time - format.parse(date)!!.time) / 86_400_000.0)
                    if (isMilestone) Line("Today is a milestone! 💞")
                    Line("${(days / 100 + 1) * 100} days in ${100 - days % 100} days")
                    Line("Next anniversary in $toYear days")
                }
            }
        }
        item {
            val stage = listOf("🌰", "🌱", "🌿", "🪴", "🌷", "🌳")[(together / 5).coerceAtMost(5)]
            Box2("Our plant $stage") {
                Line("Watered together on $together days")
                val done = water.any { it.date == date && it.by == myId }
                NookButton(if (done) "Watered today ✓" else "💧 Water it") {
                    if (!done) vm.add(NookExtra("water_${date}_$myId", myId, "water", date = date))
                }
            }
        }
        item {
            Box2("Open-when letters 💌") {
                NookField(label, { label = it }, "Open when you’re…", maxLength = 60)
                NookField(letter, { letter = it }, "Your letter", maxLines = 5, maxLength = 1000)
                NookButton("Seal letter") {
                    if (label.isNotBlank() && letter.isNotBlank()) {
                        vm.add(newExtra(myId, "letter").copy(title = label.trim(), text = letter.trim()))
                        label = ""
                        letter = ""
                    }
                }
                all.filter { it.kind == "letter" }.forEach { e ->
                    val mine = e.by == myId
                    Line("${if (e.opened) "📖" else "✉️"} Open when ${e.title}" + if (mine) " (from you)" else "") {
                        reading = e
                        if (!mine && !e.opened) vm.save { NookRepository.patch(it, "extras", e.id, mapOf("opened" to true)) }
                    }
                }
            }
        }
        item {
            Box2("Time capsule ⏳") {
                NookField(capsule, { capsule = it }, "A message for later", maxLines = 4, maxLength = 500)
                NookButton(if (capsulePhoto.isEmpty()) "📷 Add a photo" else "Photo added ✓") {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                NookButton("Pick unlock date and bury") {
                    if (capsule.isBlank() && capsulePhoto.isEmpty()) vm.toast("Add a message or photo first")
                    else {
                        val c = Calendar.getInstance()
                        DatePickerDialog(context, { _, y, m, d ->
                            val unlock = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                            vm.add(newExtra(myId, "capsule").copy(text = capsule.trim(), photo = capsulePhoto, date = unlock))
                            capsule = ""
                            capsulePhoto = ""
                        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
                    }
                }
                all.filter { it.kind == "capsule" }.forEach { e ->
                    val open = date >= e.date
                    Line(if (open) "🎁 Capsule from ${e.date}, tap to open" else "🔒 Locked until ${e.date}") {
                        if (open) reading = e
                    }
                }
            }
        }
        item {
            Box2("Wishlist 🎁") {
                NookField(wish, { wish = it }, "Something you’d like", maxLength = 100)
                NookButton("Add wish") {
                    if (wish.isNotBlank()) {
                        vm.add(newExtra(myId, "wish").copy(title = wish.trim()))
                        wish = ""
                    }
                }
                all.filter { it.kind == "wish" }.forEach { e ->
                    if (e.by == myId) Line("⭐ ${e.title} (yours)")
                    else Line("${e.title}: " + if (e.claimed) "getting this ✓" else "tap if you’re getting this") {
                        vm.save { NookRepository.patch(it, "extras", e.id, mapOf("claimed" to !e.claimed)) }
                    }
                }
            }
        }
        item {
            Box2("Memory places 📍") {
                val pinned = memories.filter { it.place.isNotBlank() }
                if (pinned.isEmpty()) Line("Tap ✏️ Edit on a memory and add its place")
                pinned.forEach { m ->
                    Line("📍 ${m.place}: ${m.title}") {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(m.place))))
                        } catch (_: Exception) {
                            vm.toast("No maps app found")
                        }
                    }
                }
            }
        }
    }

    reading?.let { e ->
        AlertDialog(
            onDismissRequest = { reading = null },
            title = { Text(if (e.kind == "letter") "Open when ${e.title}" else "Time capsule") },
            text = { Column { Text(e.text); if (e.photo.isNotEmpty()) Picture(e.photo) } },
            confirmButton = { TextButton(onClick = { reading = null }) { Text("Close") } }
        )
    }
}

// ---------- doodle pad ----------

@Composable
internal fun DoodleButton(vm: NookViewModel) {
    val p = LocalNook.current
    var open by remember { mutableStateOf(false) }
    val bitmap = remember(open) {
        Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
    }
    var strokes by remember(open) { mutableIntStateOf(0) }

    Text("✏️ doodle", color = p.pink2, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable { open = true }.padding(6.dp))
    if (!open) return

    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Draw something") },
        text = {
            val paint = remember {
                android.graphics.Paint().apply {
                    color = android.graphics.Color.rgb(214, 51, 108)
                    strokeWidth = 7f
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
            }
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White).pointerInput(bitmap) {
                    detectDragGestures { change, drag ->
                        val scale = 400f / size.width
                        val end = change.position * scale
                        val from = (change.position - drag) * scale
                        android.graphics.Canvas(bitmap).drawLine(from.x, from.y, end.x, end.y, paint)
                        strokes++
                    }
                }
            ) {
                if (strokes >= 0) drawImage(bitmap.asImageBitmap(),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (strokes > 0) {
                    val out = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 70, out)
                    val data = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    val me = vm.myId.value
                    vm.save { NookRepository.sendMessage(it,
                        NookMessage(UUID.randomUUID().toString(), me, data, "doodle", "", System.currentTimeMillis())) }
                }
                open = false
            }) { Text("Send") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } }
    )
}

@Composable
internal fun DoodleBubble(data: String, name: String) {
    Column(Modifier.width(200.dp)) {
        Text("$name drew", color = LocalNook.current.soft, fontSize = 12.sp)
        Picture(data)
    }
}
