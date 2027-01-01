package uz.pult.engine.tv

import java.io.IOException

/** A TV, TV box or speaker that plays what other devices offer (UPnP media renderer). */
data class Renderer(val name: String, val host: String, val transport: String, val rendering: String?, val id: String)

enum class PlayState { STOPPED, PLAYING, PAUSED, LOADING }

data class PlayPosition(val seconds: Int, val total: Int)

/** Shows pictures and videos of the phone on a TV: the TV gets an address and loads the file itself. */
class Dlna(private val renderer: Renderer) {

    @Throws(IOException::class)
    fun play(url: String, title: String, mime: String, size: Long) {
        call(TRANSPORT, "SetAVTransportURI", listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to metadata(url, title, mime, size)))
        call(TRANSPORT, "Play", listOf("InstanceID" to "0", "Speed" to "1"))
    }

    @Throws(IOException::class)
    fun resume() {
        call(TRANSPORT, "Play", listOf("InstanceID" to "0", "Speed" to "1"))
    }

    @Throws(IOException::class)
    fun pause() {
        call(TRANSPORT, "Pause", listOf("InstanceID" to "0"))
    }

    @Throws(IOException::class)
    fun stop() {
        call(TRANSPORT, "Stop", listOf("InstanceID" to "0"))
    }

    @Throws(IOException::class)
    fun seek(seconds: Int) {
        call(TRANSPORT, "Seek", listOf("InstanceID" to "0", "Unit" to "REL_TIME", "Target" to clock(seconds)))
    }

    @Throws(IOException::class)
    fun state(): PlayState = when (Xml.text(call(TRANSPORT, "GetTransportInfo", listOf("InstanceID" to "0")), "CurrentTransportState")) {
        "PLAYING" -> PlayState.PLAYING
        "PAUSED_PLAYBACK", "PAUSED_RECORDING" -> PlayState.PAUSED
        "TRANSITIONING" -> PlayState.LOADING
        else -> PlayState.STOPPED
    }

    @Throws(IOException::class)
    fun position(): PlayPosition {
        val answer = call(TRANSPORT, "GetPositionInfo", listOf("InstanceID" to "0"))
        return PlayPosition(seconds(Xml.text(answer, "RelTime")), seconds(Xml.text(answer, "TrackDuration")))
    }

    /** Volume 0..100, or null when the TV keeps it to itself. */
    @Throws(IOException::class)
    fun volume(): Int? {
        if (renderer.rendering == null) return null
        return Xml.text(call(RENDERING, "GetVolume", listOf("InstanceID" to "0", "Channel" to "Master")), "CurrentVolume")?.toIntOrNull()
    }

    @Throws(IOException::class)
    fun volume(level: Int) {
        if (renderer.rendering == null) return
        call(RENDERING, "SetVolume", listOf("InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to level.coerceIn(0, 100).toString()))
    }

    private fun call(service: String, action: String, arguments: List<Pair<String, String>>): String {
        val address = if (service == TRANSPORT) renderer.transport else renderer.rendering ?: throw IOException("No volume control")
        val body = buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
            append("<u:").append(action).append(" xmlns:u=\"").append(service).append("\">")
            for ((name, value) in arguments) append('<').append(name).append('>').append(Xml.escape(value)).append("</").append(name).append('>')
            append("</u:").append(action).append("></s:Body></s:Envelope>")
        }
        return LanHttp.request(
            address, "POST", body,
            mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$service#$action\"")
        )
    }

    companion object {
        private const val TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
        private const val RENDERING = "urn:schemas-upnp-org:service:RenderingControl:1"

        /** Blocks for about [millis]; every device is listed once. */
        fun search(millis: Int = 2500): List<Renderer> {
            val devices = try {
                Ssdp.search(listOf(Ssdp.RENDERER), millis)
            } catch (e: IOException) {
                return emptyList()
            }
            return devices.filter { it.location.startsWith("http://") }.distinctBy { it.location }.mapNotNull { device ->
                try {
                    describe(LanHttp.get(device.location), device.location, device.host)
                } catch (e: IOException) {
                    null
                }
            }.distinctBy { it.id }
        }

        /** Reads the description of a device; null when it can not play anything. */
        fun describe(xml: String, location: String, host: String): Renderer? {
            val base = Xml.text(xml, "URLBase")?.ifBlank { null } ?: location
            var transport: String? = null
            var rendering: String? = null
            for (service in Xml.blocks(xml, "service")) {
                val type = Xml.text(service, "serviceType").orEmpty()
                val control = Xml.text(service, "controlURL")?.ifBlank { null } ?: continue
                if (type.startsWith("urn:schemas-upnp-org:service:AVTransport:")) transport = Xml.resolve(base, control)
                if (type.startsWith("urn:schemas-upnp-org:service:RenderingControl:")) rendering = Xml.resolve(base, control)
            }
            val name = Xml.text(xml, "friendlyName")?.ifBlank { null } ?: host
            return transport?.let { Renderer(name, host, it, rendering, Xml.text(xml, "UDN")?.ifBlank { null } ?: location) }
        }

        fun clock(seconds: Int): String = "%d:%02d:%02d".format(java.util.Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)

        internal fun seconds(text: String?): Int {
            val parts = text?.substringBefore('.')?.split(':') ?: return 0
            if (parts.size != 3) return 0
            return parts.fold(0) { sum, part -> sum * 60 + (part.trim().toIntOrNull() ?: return 0) }
        }

        /** Headers TVs expect when they load the file. */
        fun features(mime: String): String = when {
            mime.startsWith("image/") -> "DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=00D00000000000000000000000000000"
            else -> "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
        }

        internal fun metadata(url: String, title: String, mime: String, size: Long): String {
            val kind = when {
                mime.startsWith("image/") -> "object.item.imageItem.photo"
                mime.startsWith("audio/") -> "object.item.audioItem.musicTrack"
                else -> "object.item.videoItem"
            }
            val length = if (size > 0) " size=\"$size\"" else ""
            return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"" +
                " xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"><item id=\"0\" parentID=\"-1\" restricted=\"1\">" +
                "<dc:title>${Xml.escape(title)}</dc:title><upnp:class>$kind</upnp:class>" +
                "<res protocolInfo=\"http-get:*:$mime:${features(mime)}\"$length>${Xml.escape(url)}</res></item></DIDL-Lite>"
        }
    }
}
