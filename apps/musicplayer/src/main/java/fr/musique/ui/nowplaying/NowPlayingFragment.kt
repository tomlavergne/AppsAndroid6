package fr.musique.ui.nowplaying

import android.content.res.ColorStateList
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import com.google.android.material.slider.Slider
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.R
import fr.musique.databinding.FragmentNowPlayingBinding
import fr.musique.player.PlayerHub
import fr.musique.player.Sleep
import fr.suite.core.ui.Accent
import fr.musique.ui.common.Fmt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class NowPlayingFragment : Fragment() {
    private var _b: FragmentNowPlayingBinding? = null
    private val b get() = _b!!
    private val vm: MainViewModel by activityViewModels()
    private val main get() = requireActivity() as MainActivity
    private var seeking = false
    private var artPath: String? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentNowPlayingBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val p = vm.player
        b.collapse.setOnClickListener { main.closePlayer() }
        b.play.setOnClickListener { p.togglePlay() }
        b.next.setOnClickListener { p.next() }
        b.prev.setOnClickListener { p.previous() }
        b.shuffle.setOnClickListener { p.toggleShuffle() }
        b.repeat.setOnClickListener { p.cycleRepeat() }
        b.like.setOnClickListener { p.state.value.path?.let { vm.userData.toggleLike(it) } }
        b.queue.setOnClickListener { QueueSheet().show(parentFragmentManager, "queue") }
        b.sleep.setOnClickListener { SleepDialog.show(requireContext()) }
        b.eq.setOnClickListener { EqSheet().show(parentFragmentManager, "eq") }
        b.more.setOnClickListener { vm.track(p.state.value.path)?.let { main.trackMenu(it) } }
        b.artist.setOnClickListener { vm.track(p.state.value.path)?.let { main.openArtist(it) } }
        b.album.setOnClickListener { vm.track(p.state.value.path)?.let { main.openAlbum(it) } }
        // Libellé au appui long, puisque ces boutons n'ont qu'une icône
        listOf(b.sleep, b.eq, b.queue, b.shuffle, b.repeat).forEach {
            androidx.appcompat.widget.TooltipCompat.setTooltipText(it, it.contentDescription)
        }
        main.b.fullPlayer.exclude = b.seek
        b.title.isSelected = true // défilement du titre long

        b.seek.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) { seeking = true }
            override fun onStopTrackingTouch(slider: Slider) {
                seeking = false
                p.seekTo(slider.value.toLong())
            }
        })
        b.seek.addOnChangeListener { _, value, fromUser -> if (fromUser) b.elapsed.text = Fmt.time(value.toLong()) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { p.state.collect { render() } }
                launch { combine(vm.likedSet, vm.library) { _, _ -> }.collect { render(force = true) } }
                launch { PlayerHub.sleep.collect { renderSleep() } }
                launch {
                    while (true) {
                        tickPosition()
                        renderSleep()
                        delay(if (main.playerOpen) 250 else 1_000)
                    }
                }
            }
        }
    }

    private fun render(force: Boolean = false) {
        val s = vm.player.state.value
        b.title.text = s.title
        b.artist.text = s.artist
        b.album.text = s.album
        b.play.setImageResource(if (s.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        val on = ColorStateList.valueOf(Accent.primary(requireContext()))
        val off = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), fr.suite.core.ui.R.color.on_surface_variant))
        b.shuffle.iconTint = if (s.shuffle) on else off
        b.repeat.iconTint = if (s.repeat != Player.REPEAT_MODE_OFF) on else off
        b.repeat.setIconResource(if (s.repeat == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        val liked = s.path != null && s.path in vm.likedSet.value
        b.like.setIconResource(if (liked) R.drawable.ic_heart else R.drawable.ic_heart_outline)
        b.like.iconTint = if (liked) on else ColorStateList.valueOf(ContextCompat.getColor(requireContext(), fr.suite.core.ui.R.color.on_bg))
        if (force || s.path != artPath) {
            artPath = s.path
            vm.app.art.load(b.art, vm.track(s.path), 360)
        }
        b.total.text = Fmt.time(s.duration)
        tickPosition()
    }

    private fun tickPosition() {
        if (seeking) return
        val d = vm.player.state.value.duration.coerceAtLeast(1)
        val pos = vm.player.position.coerceIn(0, d)
        b.seek.valueTo = d.toFloat()
        b.seek.value = pos.toFloat()
        b.elapsed.text = Fmt.time(pos)
    }

    private fun renderSleep() {
        // Icône seule ; temps restant (ou « fin ») à côté quand le minuteur est actif
        b.sleep.text = when (val s = PlayerHub.sleep.value) {
            Sleep.Off -> ""
            Sleep.EndOfTrack -> " fin"
            is Sleep.At -> " " + Fmt.time((s.endElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
        val active = PlayerHub.sleep.value != Sleep.Off
        val c = if (active) Accent.primary(requireContext()) else ContextCompat.getColor(requireContext(), fr.suite.core.ui.R.color.on_surface_variant)
        b.sleep.setTextColor(c)
        b.sleep.iconTint = ColorStateList.valueOf(c)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
