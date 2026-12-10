package com.codetrio.spatialflow.nook

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val SongTags = listOf("💭 when I miss you", "🚗 road trip", "🌙 sleepy", "☀️ happy")

internal fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

private fun NookViewModel.write(block: suspend (code: String, me: String) -> Unit) {
    val code = roomCode.value
    val me = myId.value
    if (code.isBlank() || me.isBlank()) return
    viewModelScope.launch {
        try { block(code, me) } catch (_: Exception) { toast("Couldn’t save, try again 🥺") }
    }
}

internal fun NookViewModel.dedicate(note: String): Boolean {
    val now = currentSongForMemory()
    if (now == null) {
        toast("Play a song first 🎧")
        return false
    }
    write { code, me ->
        val m = NookMessage(UUID.randomUUID().toString(), me, note.trim(), "song", "",
            System.currentTimeMillis(), now.first, now.second)
        NookRepository.sendMessage(code, m)
    }
    return true
}

internal fun NookViewModel.pinOurSong(s: NookSong) = write { code, _ ->
    NookRepository.saveRoomInfo(code, mapOf("ourSong" to s.song, "ourSongUrl" to s.songUrl))
    toast("Pinned as our song 📌")
}

internal fun NookViewModel.toggleTag(s: NookSong, tag: String) = write { code, _ ->
    val tags = if (tag in s.tags) s.tags - tag else s.tags + tag
    NookRepository.patch(code, "songs", s.id, mapOf("tags" to tags))
}

@Composable
private fun TodayCard(title: String, content: @Composable ColumnScope.() -> Unit) {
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
private fun SwapPhoto(data: String?, who: String, modifier: Modifier) {
    val p = LocalNook.current
    val image = remember(data) { data?.let { NookImages.decodeBase64(it)?.asImageBitmap() } }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val box = Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(14.dp))
        if (image != null) {
            Image(image, "$who today", box, contentScale = ContentScale.Crop)
        } else {
            Box(box.background(p.bg), contentAlignment = Alignment.Center) { Text("📷", fontSize = 28.sp) }
        }
        Text(who, color = p.soft, fontSize = 12.sp)
    }
}

@Composable
internal fun TodayTab(
    vm: NookViewModel,
    people: Map<String, NookPerson>,
    myId: String,
    memories: List<NookMemory>,
    bottomPad: Dp
) {
    val p = LocalNook.current
    val room by vm.roomCode.collectAsStateWithLifecycle()
    val photoFlow = remember(room) { NookRepository.dayPhotos(room).catch { vm.toast("Couldn’t load photos 🥺") } }
    val todoFlow = remember(room) { NookRepository.bucket(room).catch { vm.toast("Couldn’t load the list 🥺") } }
    val photos by photoFlow.collectAsStateWithLifecycle(emptyList())
    val todos by todoFlow.collectAsStateWithLifecycle(emptyList())
    val date = today()
    val other = people.values.firstOrNull { it.id != myId }
    var idea by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.write { code, me ->
            val data = withContext(Dispatchers.IO) {
                NookImages.toBase64Jpeg(vm.getApplication<Application>().contentResolver, uri)
            }
            if (data == null) vm.toast("Couldn’t read that picture 🥺")
            else NookRepository.put(code, "dayPhotos", "${date}_$me",
                NookDayPhoto("${date}_$me", me, date, data, System.currentTimeMillis()))
        }
    }

    // Same day in an earlier year, or the same day last month.
    val lastMonth = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        .format(Calendar.getInstance().apply { add(Calendar.MONTH, -1) }.time)
    val onThisDay = memories.filter {
        it.date == lastMonth || (it.date < date && it.date.takeLast(5) == date.takeLast(5))
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = bottomPad + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TodayCard("How are you today?") {
                val mine = people[myId]?.takeIf { it.dayMoodDate == date }?.dayMood
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("🥰", "😊", "🥺", "😢", "😤", "😴").forEach { m ->
                        EmojiChip(m, selected = mine == m) {
                            vm.write { code, me ->
                                NookRepository.patch(code, "people", me, mapOf("dayMood" to m, "dayMoodDate" to date))
                            }
                        }
                    }
                }
            }
        }
        item {
            TodayCard("What we’re doing right now") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SwapPhoto(photos.firstOrNull { it.date == date && it.by == myId }?.photo, "You", Modifier.weight(1f))
                    SwapPhoto(photos.firstOrNull { it.date == date && it.by == other?.id }?.photo,
                        other?.name ?: "Your person", Modifier.weight(1f))
                }
                NookButton("📸 Post today’s photo") {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
        }
        if (onThisDay.isNotEmpty()) item {
            TodayCard("On this day 🕰️") {
                onThisDay.forEach { m ->
                    Text("${m.emoji} ${m.title} (${m.date})", color = p.ink, fontSize = 14.sp)
                    m.photos.firstOrNull()?.let { SwapPhoto(it, m.note, Modifier.width(160.dp)) }
                }
            }
        }
        item {
            TodayCard("Our bucket list 🪣") {
                NookField(idea, { idea = it }, "Something to do together…", maxLength = 100)
                NookButton("➕ Add to list") {
                    val text = idea.trim()
                    if (text.isNotEmpty()) {
                        val id = UUID.randomUUID().toString()
                        vm.write { code, _ ->
                            NookRepository.put(code, "bucket", id, NookTodo(id, text, false, System.currentTimeMillis()))
                        }
                        idea = ""
                    }
                }
            }
        }
        items(todos, key = { it.id }) { t ->
            TodayCard((if (t.done) "✅ " else "⬜ ") + "Tap to " + if (t.done) "untick" else "tick off") {
                Text(
                    t.text, color = p.ink, fontSize = 15.sp,
                    textDecoration = if (t.done) TextDecoration.LineThrough else null,
                    modifier = Modifier.fillMaxWidth().clickable {
                        vm.write { code, _ -> NookRepository.patch(code, "bucket", t.id, mapOf("done" to !t.done)) }
                    }.padding(vertical = 4.dp)
                )
            }
        }
    }
}
