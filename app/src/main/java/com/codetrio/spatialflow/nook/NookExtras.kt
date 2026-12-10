package com.codetrio.spatialflow.nook

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

// ---------- voice notes ----------

@Composable
internal fun VoiceButton(vm: NookViewModel) {
    val p = LocalNook.current
    val context = LocalContext.current
    val file = remember { File(context.cacheDir, "nook_voice.m4a") }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var started by remember { mutableLongStateOf(0L) }

    fun start() {
        @Suppress("DEPRECATION")
        val r = MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(24_000)
            r.setAudioSamplingRate(22_050)
            r.setMaxDuration(60_000) // keeps the note well under Firestore's 1 MB limit
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            started = System.currentTimeMillis()
        } catch (_: Exception) {
            r.release()
            vm.toast("Couldn’t start recording 🥺")
        }
    }

    fun send() {
        val r = recorder ?: return
        recorder = null
        // stop() can throw after the 60s limit or on a very short tap; the file check covers it.
        try { r.stop() } catch (_: Exception) {}
        r.release()
        val seconds = ((System.currentTimeMillis() - started) / 1000).coerceAtMost(60)
        val code = vm.roomCode.value
        val me = vm.myId.value
        if (seconds < 1 || file.length() == 0L || me.isBlank()) return
        val data = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        val id = UUID.randomUUID().toString()
        vm.viewModelScope.launch {
            try {
                NookRepository.put(code, "voice", id, mapOf("data" to data))
                NookRepository.sendMessage(code,
                    NookMessage(id, me, "$seconds", "voice", "", System.currentTimeMillis()))
            } catch (_: Exception) {
                vm.toast("Couldn’t send the voice note 🥺")
            }
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        vm.toast(if (ok) "Tap 🎙 again to record" else "Allow the microphone to record 🎙")
    }
    DisposableEffect(Unit) { onDispose { recorder?.release() } }

    Text(
        if (recorder == null) "🎙 voice" else "⏹ stop and send",
        color = p.pink2, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (recorder != null) send() else if (granted) start() else ask.launch(Manifest.permission.RECORD_AUDIO)
        }.padding(6.dp)
    )
}

@Composable
internal fun VoiceBubble(vm: NookViewModel, m: NookMessage, name: String) {
    val p = LocalNook.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stop() {
        player?.release()
        player = null
    }
    DisposableEffect(m.id) { onDispose { stop() } }

    Text(
        "${if (player == null) "▶" else "⏹"} $name’s voice note (${m.text}s)",
        color = p.ink, fontSize = 15.sp,
        modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(p.card).clickable {
            if (player != null) stop() else scope.launch {
                try {
                    val data = NookRepository.voice(vm.roomCode.value, m.id)
                    val file = File(context.cacheDir, "voice_${m.id}.m4a")
                    file.writeBytes(Base64.decode(data, Base64.NO_WRAP))
                    stop()
                    player = MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        setOnCompletionListener { stop() }
                        prepare()
                        start()
                    }
                } catch (_: Exception) {
                    vm.toast("Couldn’t play it 🥺")
                }
            }
        }.padding(14.dp)
    )
}

// ---------- quiz ----------

private val Quiz = listOf(
    "Comfort food?" to listOf("Noodles", "Rice", "Pizza", "Something sweet"),
    "Perfect day off?" to listOf("Sleeping in", "Going out", "Gaming", "Movies"),
    "When upset, I want…" to listOf("A hug", "Space", "To talk", "Food"),
    "Dream trip?" to listOf("Beach", "Mountains", "Big city", "Theme park"),
    "Favourite drink?" to listOf("Coffee", "Tea", "Bubble tea", "Water"),
    "I feel most loved by…" to listOf("Words", "Time together", "Gifts", "Help")
)

data class NookQuiz(
    val id: String = "",
    val mine: Map<String, Int> = emptyMap(),
    val guess: Map<String, Int> = emptyMap()
)

@Composable
internal fun QuizCard(vm: NookViewModel, myId: String, other: NookPerson?) {
    val p = LocalNook.current
    val room by vm.roomCode.collectAsStateWithLifecycle()
    val flow = remember(room) { NookRepository.quiz(room).catch { vm.toast("Couldn’t load the quiz 🥺") } }
    val all by flow.collectAsStateWithLifecycle(emptyList())
    val me = all.firstOrNull { it.id == myId } ?: NookQuiz(myId)
    val them = all.firstOrNull { it.id == other?.id } ?: NookQuiz()
    val name = other?.name ?: "your person"
    var guessing by remember { mutableStateOf(false) }
    val picked = if (guessing) me.guess else me.mine

    fun score(guess: Map<String, Int>, real: Map<String, Int>) =
        "${guess.count { real[it.key] == it.value }}/${guess.keys.count { it in real }}"

    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(p.card).border(2.dp, p.line, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("How well do you know me? 🧠", color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("Your score: ${score(me.guess, them.mine)}   $name: ${score(them.guess, me.mine)}",
            color = p.soft, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(onClick = { guessing = false }) { Text(if (!guessing) "✓ About me" else "About me", color = p.ink) }
            Pill(onClick = { guessing = true }) { Text(if (guessing) "✓ Guess $name" else "Guess $name", color = p.ink) }
        }
        Quiz.forEachIndexed { i, (question, options) ->
            Text(question, color = p.ink, fontSize = 14.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEachIndexed { j, option ->
                    Pill(onClick = {
                        // A guess is locked once made, so the score stays fair.
                        if (myId.isNotBlank() && !(guessing && "$i" in me.guess)) vm.viewModelScope.launch {
                            try {
                                val field = if (guessing) "guess" else "mine"
                                NookRepository.patch(room, "quiz", myId, mapOf("id" to myId, field to mapOf("$i" to j)))
                            } catch (_: Exception) {
                                vm.toast("Couldn’t save 🥺")
                            }
                        }
                    }) { Text(if (picked["$i"] == j) "✓ $option" else option, color = p.ink, fontSize = 12.sp) }
                }
            }
        }
    }
}
