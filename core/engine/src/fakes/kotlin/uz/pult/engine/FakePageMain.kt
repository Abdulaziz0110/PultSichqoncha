package uz.pult.engine

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList

/** The page of the phone for browsers, on port 8899, with PIN 4821. "allow", "refuse" and "file NAME SIZE" come from the standard input. */
fun main(args: Array<String>) {
    val web = File(args[0])
    val shared = CopyOnWriteArrayList<SharedFile>()
    var waiting = emptyList<Visitor>()
    val backend = object : ShareBackend {
        override val pinPage = File(web, "pin.html").readText()
        override val mainPage = File(web, "main.html").readText()
        override fun files(): List<SharedFile> = shared
        override fun program() = SharedFile("pc", "PultServer.exe", 4, "application/octet-stream") { ByteArrayInputStream("MZ12".toByteArray()) }
        override fun programCode() = "482913"
        override fun receive(name: String, length: Long, input: InputStream) = println("RECEIVED $name ${input.readBytes().size}")
        override fun onTransfer(transfer: Transfer) = Unit
        override fun onVisitors(visitors: List<Visitor>) {
            waiting = visitors
            println("VISITORS ${visitors.size}")
        }
    }
    val server = ShareServer(backend, "4821")
    println("READY ${server.start(listOf(8899))}")
    while (true) {
        val line = readlnOrNull() ?: break
        when {
            line == "allow" || line == "refuse" -> waiting.firstOrNull()?.let { server.answerVisitor(it.id, line == "allow") }
            line.startsWith("file ") -> {
                val size = line.substringAfterLast(' ').toInt()
                shared.add(SharedFile("f${shared.size}", line.substringAfter("file ").substringBeforeLast(' '), size.toLong(), "application/octet-stream") { ByteArrayInputStream(ByteArray(size)) })
            }
        }
    }
}
