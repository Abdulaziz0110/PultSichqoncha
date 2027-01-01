package uz.pult.sichqoncha

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import uz.pult.sichqoncha.bt.BtAppLink
import uz.pult.sichqoncha.cast.CastManager
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.hid.HidController
import uz.pult.sichqoncha.link.LinkHub
import uz.pult.sichqoncha.link.PcInbox
import uz.pult.sichqoncha.net.NetLink
import uz.pult.sichqoncha.share.ShareManager
import uz.pult.sichqoncha.tv.TvLink
import uz.pult.sichqoncha.update.News
import uz.pult.sichqoncha.update.Problems
import uz.pult.sichqoncha.update.Updater

/** Manual dependency container (no DI framework). */
class AppContainer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val news: News = News(context)
    val problems: Problems = Problems(context)
    val settings: SettingsStore = SettingsStore(context)
    val hid: HidController = HidController(context)
    private val inbox: PcInbox = PcInbox()
    val btApp: BtAppLink = BtAppLink(context, inbox)
    val net: NetLink = NetLink(context, inbox)
    val tv: TvLink = TvLink(context, settings)
    val share: ShareManager = ShareManager(context, settings, net, inbox)
    val cast: CastManager = CastManager(context, share)
    val hub: LinkHub = LinkHub(context.applicationContext, settings, hid, btApp, net, tv, share, inbox)
    val updater: Updater = Updater(context.applicationContext, scope, inUse = { hub.state.value.busy || cast.state.value.active })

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
