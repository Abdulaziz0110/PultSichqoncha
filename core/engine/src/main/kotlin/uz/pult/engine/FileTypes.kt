package uz.pult.engine

/** Types of files by the end of their names, for when nobody else tells. */
object FileTypes {
    const val UNKNOWN = "application/octet-stream"

    private val BY_END = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp", "heic" to "image/heic", "bmp" to "image/bmp",
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mkv" to "video/x-matroska", "webm" to "video/webm", "avi" to "video/x-msvideo", "mov" to "video/quicktime",
        "3gp" to "video/3gpp", "ts" to "video/mp2t", "mpg" to "video/mpeg", "mpeg" to "video/mpeg", "wmv" to "video/x-ms-wmv",
        "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg", "opus" to "audio/ogg", "wav" to "audio/x-wav", "flac" to "audio/flac", "amr" to "audio/amr",
        "pdf" to "application/pdf", "txt" to "text/plain", "html" to "text/html", "csv" to "text/csv", "zip" to "application/zip", "rar" to "application/vnd.rar", "7z" to "application/x-7z-compressed",
        "doc" to "application/msword", "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel", "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint", "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "apk" to "application/vnd.android.package-archive"
    )

    fun of(name: String): String = BY_END[name.substringAfterLast('.', "").lowercase()] ?: UNKNOWN
}
