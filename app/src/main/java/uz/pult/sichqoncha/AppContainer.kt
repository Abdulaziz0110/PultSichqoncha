package uz.pult.sichqoncha

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uz.pult.engine.tv.AndroidTv
import uz.pult.engine.tv.Dlna
import uz.pult.engine.tv.FoundTv
import uz.pult.engine.tv.Renderer
import uz.pult.engine.tv.TvFinder
import uz.pult.sichqoncha.bt.BtAppLink
import uz.pult.sichqoncha.cast.CastManager
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.hid.HidController
import uz.pult.sichqoncha.link.LinkHub
import uz.pult.sichqoncha.link.PcInbox
import uz.pult.sichqoncha.net.NetLink
import uz.pult.sichqoncha.outside.PultWidget
import uz.pult.sichqoncha.share.ShareManager
import uz.pult.sichqoncha.share.lanAddresses
import uz.pult.sichqoncha.tv.TvLink
import uz.pult.sichqoncha.update.News
import uz.pult.sichqoncha.update.Problems
import uz.pult.sichqoncha.update.Updater

/** Manual dependency container (no DI framework). */
class AppContainer(
    context: Context,
    /** Tests look for pretend TVs on this machine instead of in the network. */
    findTvs: (Int) -> List<FoundTv> = { TvFinder.search(it) },
    findScreens: (Int) -> List<Renderer> = { Dlna.search(it) },
    pairingPort: Int = AndroidTv.PAIRING_PORT,
    addresses: () -> List<String> = ::lanAddresses
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val news: News = News(context)
    val problems: Problems = Problems(context)
    val settings: SettingsStore = SettingsStore(context)
    val hid: HidController = HidController(context)
    private val inbox: PcInbox = PcInbox()
    val btApp: BtAppLink = BtAppLink(context, inbox)
    val net: NetLink = NetLink(context, inbox)
    val tv: TvLink = TvLink(context, settings, findTvs, pairingPort)
    val share: ShareManager = ShareManager(context, settings, net, inbox, addresses)
    val cast: CastManager = CastManager(context, share, findScreens)
    val hub: LinkHub = LinkHub(context.applicationContext, settings, hid, btApp, net, tv, share, inbox)
    val updater: Updater = Updater(context.applicationContext, scope, inUse = { hub.state.value.busy || cast.state.value.active })

    init {
        hub.casting = { cast.state.value.active }
        // The widget shows the device used last.
        scope.launch { settings.devices.collect { PultWidget.refresh(context.applicationContext) } }
    }

    /** Text for "copy the problem": states of the links, no names, codes or addresses. */
    fun report(): String {
        val link = hub.state.value
        val bluetooth = hid.state.value
        return problems.report(
            listOf(
                "Aloqa: ${link.phase} ${link.kind ?: ""} yopiq=${link.sealed}",
                "Tarmoq: ${net.state.value.status} ${net.state.value.error}, tinglash=${net.state.value.listening}",
                "TV: ${tv.state.value.status} ${tv.state.value.error} ${tv.state.value.device?.kind ?: ""}",
                "Bluetooth: ${bluetooth.status} ${bluetooth.hint}; dastur: ${btApp.state.value.status}",
                "Bluetooth voqealari: " + bluetooth.log.takeLast(12).joinToString(" ") { it.time + "=" + it.event.name },
                "Kompyuter dasturi: ${hub.inbox.info.value?.version ?: "yo'q"}"
            )
        )
    }
}
