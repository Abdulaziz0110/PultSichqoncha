package uz.pult.sichqoncha

import android.content.Context
import uz.pult.sichqoncha.bt.BtAppLink
import uz.pult.sichqoncha.data.SettingsStore
import uz.pult.sichqoncha.hid.HidController
import uz.pult.sichqoncha.link.LinkHub
import uz.pult.sichqoncha.link.PcInbox
import uz.pult.sichqoncha.net.NetLink
import uz.pult.sichqoncha.share.ShareManager

/** Manual dependency container (no DI framework). */
class AppContainer(context: Context) {
    val settings: SettingsStore = SettingsStore(context)
    val hid: HidController = HidController(context)
    private val inbox: PcInbox = PcInbox()
    val btApp: BtAppLink = BtAppLink(context, inbox)
    val net: NetLink = NetLink(context, inbox)
    val share: ShareManager = ShareManager(context, settings, net, inbox)
    val hub: LinkHub = LinkHub(context.applicationContext, settings, hid, btApp, net, share, inbox)
}
