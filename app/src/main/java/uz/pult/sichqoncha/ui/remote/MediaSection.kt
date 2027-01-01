package uz.pult.sichqoncha.ui.remote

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.net.URLEncoder
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import uz.pult.engine.ConsumerKeys
import uz.pult.engine.Keys
import uz.pult.engine.Modifiers
import uz.pult.engine.tv.TvAbility
import uz.pult.engine.tv.TvKey
import uz.pult.sichqoncha.R
import uz.pult.sichqoncha.data.PlayerMode
import uz.pult.sichqoncha.link.LinkKind
import uz.pult.sichqoncha.ui.MainViewModel
import uz.pult.sichqoncha.ui.look.Choice
import uz.pult.sichqoncha.ui.look.Field
import uz.pult.sichqoncha.ui.look.Key
import uz.pult.sichqoncha.ui.look.KeyKind
import uz.pult.sichqoncha.ui.look.LocalLook
import uz.pult.sichqoncha.ui.look.MainKey
import uz.pult.sichqoncha.ui.look.Plate
import uz.pult.sichqoncha.ui.look.Sheet
import uz.pult.sichqoncha.ui.look.Sign
import uz.pult.sichqoncha.ui.look.SignKey
import uz.pult.sichqoncha.ui.look.Slide
import uz.pult.sichqoncha.ui.look.WordKey
import uz.pult.sichqoncha.ui.look.Words
import uz.pult.sichqoncha.ui.look.rememberHeld

/** The keys one kind of player understands. */
private class Player(val back: Face, val play: Face, val forward: Face, val extra: List<Face>)

private val PLAYERS = mapOf(
    PlayerMode.YOUTUBE to Player(
        Face(R.string.p_back_10, 0, 0x0D, R.drawable.ic_rewind), Face(R.string.k_play, 0, 0x0E, R.drawable.ic_player), Face(R.string.p_forward_10, 0, Keys.L, R.drawable.ic_forward),
        listOf(
            Face(R.string.p_previous, Modifiers.SHIFT, Keys.P, R.drawable.ic_previous), Face(R.string.p_full, 0, Keys.F, R.drawable.ic_full), Face(R.string.p_next, Modifiers.SHIFT, Keys.N, R.drawable.ic_next),
            Face(R.string.p_slower, Modifiers.SHIFT, 0x36, R.drawable.ic_minus), Face(R.string.p_subtitles, 0, Keys.C, R.drawable.ic_subtitles), Face(R.string.p_faster, Modifiers.SHIFT, 0x37, R.drawable.ic_add)
        )
    ),
    PlayerMode.VIDEO to Player(
        Face(R.string.p_back, 0, Keys.LEFT, R.drawable.ic_rewind), Face(R.string.k_play, 0, Keys.SPACE, R.drawable.ic_player), Face(R.string.p_forward, 0, Keys.RIGHT, R.drawable.ic_forward),
        listOf(
            Face(R.string.p_previous, 0, ConsumerKeys.PREV_TRACK, R.drawable.ic_previous, media = true), Face(R.string.p_full, 0, Keys.F, R.drawable.ic_full),
            Face(R.string.p_next, 0, ConsumerKeys.NEXT_TRACK, R.drawable.ic_next, media = true),
            Face(R.string.p_full_windows, Modifiers.ALT, Keys.ENTER, R.drawable.ic_screen), Face(R.string.p_subtitles, 0, Keys.V, R.drawable.ic_subtitles), Face(R.string.p_exit, 0, Keys.ESCAPE, R.drawable.ic_full_exit)
        )
    ),
    PlayerMode.MUSIC to Player(
        Face(R.string.p_previous, 0, ConsumerKeys.PREV_TRACK, R.drawable.ic_previous, media = true), Face(R.string.k_play, 0, ConsumerKeys.PLAY_PAUSE, R.drawable.ic_player, media = true),
        Face(R.string.p_next, 0, ConsumerKeys.NEXT_TRACK, R.drawable.ic_next, media = true),
        listOf(Face(R.string.p_stop, 0, ConsumerKeys.STOP, R.drawable.ic_stop, media = true))
    )
)

/** Sound and players. */
@Composable
fun MediaSection(vm: MainViewModel, modifier: Modifier = Modifier) {
    val link by vm.link.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        VolumePlate(vm)
        if (link.kind == LinkKind.TV) {
            TvPlayer(vm)
            return@Column
        }
        var searching by rememberSaveable { mutableStateOf(false) }
        Choice(
            listOf(PlayerMode.YOUTUBE to "YouTube", PlayerMode.VIDEO to stringResource(R.string.player_video), PlayerMode.MUSIC to stringResource(R.string.player_music)),
            settings.player, { mode -> vm.updateSettings { it.copy(player = mode) } }
        )
        val player = PLAYERS.getValue(settings.player)
        BigKeys(
            player.back.icon to player.back.name, player.forward.icon to player.forward.name,
            { player.back.press(vm) }, { player.play.press(vm) }, { player.forward.press(vm) }
        )
        for (row in player.extra.chunked(3)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (face in row) CaptionKey(face.icon ?: R.drawable.ic_play, stringResource(face.name), { face.press(vm) }, Modifier.weight(1f))
            }
        }
        if (settings.player == PlayerMode.YOUTUBE) WordKey(stringResource(R.string.youtube_search), { searching = true }, Modifier.fillMaxWidth(), icon = R.drawable.ic_search, minHeight = 52.dp)
        YoutubeSearch(searching, { searching = false }, vm)
    }
}

@Composable
private fun YoutubeSearch(open: Boolean, onClose: () -> Unit, vm: MainViewModel) {
    Sheet(open, onClose, stringResource(R.string.youtube_search)) {
        var text by rememberSaveable { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val go = {
            if (text.isNotBlank()) {
                vm.open("https://www.youtube.com/results?search_query=" + URLEncoder.encode(text.trim(), "UTF-8"))
                onClose()
            }
        }
        Field(
            text, { text = it }, stringResource(R.string.youtube_hint), Modifier.fillMaxWidth().focusRequester(focus),
            KeyboardOptions(imeAction = ImeAction.Search), KeyboardActions(onSearch = { go() })
        )
        MainKey(stringResource(R.string.youtube_go), go, icon = R.drawable.ic_search, enabled = text.isNotBlank())
    }
}

/** The real volume where the other side tells it, otherwise two keys. */
@Composable
fun VolumePlate(vm: MainViewModel, modifier: Modifier = Modifier) {
    val look = LocalLook.current
    val link by vm.link.collectAsStateWithLifecycle()
    val info by vm.pcInfo.collectAsStateWithLifecycle()
    val sound by vm.pcVolume.collectAsStateWithLifecycle()
    val tv by vm.tvState.collectAsStateWithLifecycle()
    val onTv = link.kind == LinkKind.TV
    LaunchedEffect(info?.hasVolume) {
        // Somebody may turn the volume on the computer itself.
        while (info?.hasVolume == true) {
            vm.askVolume()
            delay(2500)
        }
    }
    val level = if (onTv) tv.tv.volume?.let { it * 100 / maxOf(1, tv.tv.volumeMax) } else sound?.level
    val muted = if (onTv) tv.tv.muted else sound?.muted == true
    val canSet = if (onTv) TvAbility.VOLUME_LEVEL in tv.abilities else sound != null
    Plate(modifier, padding = 12.dp, gap = 4.dp) {
        val (shown, hold) = rememberHeld((level ?: 0).toFloat())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (level != null) {
                Text(stringResource(R.string.percent, shown.roundToInt()), Modifier.weight(1f), color = if (muted) look.muted else look.ink, style = Words.number, maxLines = 1)
            } else {
                Text(stringResource(R.string.volume), Modifier.weight(1f), color = look.ink, style = Words.name)
            }
            SignKey(
                R.drawable.ic_mute, stringResource(R.string.k_mute), { if (onTv) vm.tvKey(TvKey.MUTE) else vm.toggleMute() },
                Modifier.size(58.dp, 52.dp), if (muted) KeyKind.DANGER else KeyKind.DARK
            )
            for ((icon, name, key) in listOf(Triple(R.drawable.ic_volume_down, R.string.k_volume_down, TvKey.VOLUME_DOWN), Triple(R.drawable.ic_volume_up, R.string.k_volume_up, TvKey.VOLUME_UP))) {
                RepeatKey(
                    {
                        when {
                            onTv -> vm.tvKey(key)
                            sound != null -> vm.setVolume((((sound?.level ?: 0) + if (key == TvKey.VOLUME_UP) 2 else -2)).coerceIn(0, 100))
                            else -> vm.media(if (key == TvKey.VOLUME_UP) ConsumerKeys.VOLUME_UP else ConsumerKeys.VOLUME_DOWN)
                        }
                    }, stringResource(name), Modifier.size(58.dp, 52.dp), KeyKind.DARK
                ) { Sign(icon, size = 26.dp) }
            }
        }
        if (canSet) Slide(
            shown, {
                hold(it)
                vm.setVolume(it.roundToInt())
            }, stringResource(R.string.volume), range = 0f..100f, onDone = { hold(null) }
        )
    }
}

/** Back, play and forward: the keys pressed without looking. */
@Composable
private fun BigKeys(back: Pair<Int?, Int>, forward: Pair<Int?, Int>, onBack: () -> Unit, onPlay: () -> Unit, onForward: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SignKey(back.first ?: R.drawable.ic_rewind, stringResource(back.second), onBack, Modifier.weight(1f).height(96.dp), size = 38.dp)
        SignKey(R.drawable.ic_player, stringResource(R.string.k_play), onPlay, Modifier.weight(1.35f).height(96.dp), KeyKind.MAIN, size = 50.dp)
        SignKey(forward.first ?: R.drawable.ic_forward, stringResource(forward.second), onForward, Modifier.weight(1f).height(96.dp), size = 38.dp)
    }
}

@Composable
fun CaptionKey(icon: Int, text: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: KeyKind = KeyKind.PLAIN, height: Dp = 70.dp) {
    Key(onClick, modifier.height(height), kind) {
        Column(Modifier.padding(horizontal = 3.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Sign(icon, size = 24.dp)
            Text(text, style = Words.tiny, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

@Composable
private fun TvPlayer(vm: MainViewModel) {
    BigKeys(
        R.drawable.ic_rewind to R.string.p_back, R.drawable.ic_forward to R.string.p_forward,
        { vm.tvKey(TvKey.REWIND) }, { vm.tvKey(TvKey.PLAY_PAUSE) }, { vm.tvKey(TvKey.FORWARD) }
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CaptionKey(R.drawable.ic_previous, stringResource(R.string.p_previous), { vm.tvKey(TvKey.PREVIOUS) }, Modifier.weight(1f))
        CaptionKey(R.drawable.ic_stop, stringResource(R.string.p_stop), { vm.tvKey(TvKey.STOP) }, Modifier.weight(1f))
        CaptionKey(R.drawable.ic_next, stringResource(R.string.p_next), { vm.tvKey(TvKey.NEXT) }, Modifier.weight(1f))
        CaptionKey(R.drawable.ic_subtitles, stringResource(R.string.p_subtitles), { vm.tvKey(TvKey.SUBTITLES) }, Modifier.weight(1f))
    }
}
