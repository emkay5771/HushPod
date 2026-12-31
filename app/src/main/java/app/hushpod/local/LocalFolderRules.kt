package app.hushpod.local

import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.LocalOrder
import java.util.Locale

/** A file found in a folder. [path] is relative to the folder that was read, with "/" between folders. */
data class FoundFile(
    val path: String,
    val uri: String,
    val size: Long,
    val modified: Long
) {
    val name: String get() = path.substringAfterLast('/')
    val extension: String get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val parent: String get() = path.substringBeforeLast('/', "")
}

/** A folder and what's in it. [documentId] is the phone's own id for it. */
data class FoundFolder(
    val name: String,
    val documentId: String,
    val audio: List<FoundFile> = emptyList(),
    val images: List<FoundFile> = emptyList(),
    val folders: List<FoundFolder> = emptyList(),
    /** Where it is inside the folder that was read: "" for that folder itself, else "Author/Book/". */
    val prefix: String = ""
) {
    /** The same folder with its files' paths counted from itself, the way a show stores them. */
    fun asRoot(): FoundFolder {
        if (prefix.isEmpty()) return this
        fun strip(folder: FoundFolder): FoundFolder = folder.copy(
            audio = folder.audio.map { it.copy(path = it.path.removePrefix(prefix)) },
            images = folder.images.map { it.copy(path = it.path.removePrefix(prefix)) },
            folders = folder.folders.map(::strip),
            prefix = folder.prefix.removePrefix(prefix)
        )
        return strip(this)
    }

    /** Every audio file in it and in the folders inside it. */
    fun allAudio(): List<FoundFile> = audio + folders.flatMap { it.allAudio() }
    fun allImages(): List<FoundFile> = images + folders.flatMap { it.allImages() }
}

/** The tags saved in an audio file. */
data class FileTags(
    val title: String = "",
    val album: String = "",
    val author: String = "",
    val genre: String = "",
    val track: Int? = null,
    val disc: Int? = null,
    val durationMs: Long = 0L
)

/** A file with its tags, before it has a place in the order. */
data class TaggedFile(val file: FoundFile, val tags: FileTags)

/** The rules for turning folders into shows. Nothing here touches the phone's storage. */
object LocalFolderRules {
    /** What the player can play. Audible's own formats (.aa, .aax) are locked, so they aren't here. */
    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "m4b", "aac", "flac", "ogg", "oga", "opus", "wav", "mka", "amr", "3gp"
    )
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    private val COVER_NAMES = listOf("cover", "folder", "front", "artwork", "albumart")

    /** "CD 1", "Disc 02", "disk3", "Part 1": pieces of one book, not books of their own. */
    private val DISC_FOLDER = Regex("(?i)^(?:.*[\\s._(\\[-])?(?:cd|disc|disk|disque|disco)[\\s._-]*\\d{1,3}\\b.*$")
    private val PART_FOLDER = Regex("(?i)^(?:part|pt|teil|parte|partie|bölüm)[\\s._-]*\\d{1,3}\\b.*$")
    private val NUMBER_FOLDER = Regex("^\\d{1,3}$")
    private val AUDIOBOOK_WORDS = listOf(
        "audiobook", "audio book", "hörbuch", "hoerbuch", "livre audio", "audiolibro", "audiolivre", "sesli kitap", "spoken"
    )
    private val LEADING_NUMBER = Regex("^\\s*\\d{1,3}\\s*[.)_\\-–—:]*\\s+|^\\s*\\d{1,3}\\s*[.)_\\-–—:]+\\s*")

    fun isAudio(name: String): Boolean = !name.startsWith(".") && ext(name) in AUDIO_EXTENSIONS
    fun isImage(name: String): Boolean = !name.startsWith(".") && ext(name) in IMAGE_EXTENSIONS
    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    /**
     * The folders that each become a show.
     *
     * A folder with audio files directly in it is one show, with whatever is in the folders inside it. A folder that
     * only holds folders is split, all the way down ("Audiobooks/Author/Book"), unless they're the discs of one book.
     */
    fun shows(root: FoundFolder): List<FoundFolder> {
        if (root.audio.isNotEmpty()) return listOf(root)
        val withAudio = root.folders.filter { it.allAudio().isNotEmpty() }
        if (withAudio.isEmpty()) return emptyList()
        if (withAudio.all { looksLikeDisc(it.name) }) return listOf(root)
        return withAudio.flatMap(::shows)
    }

    private fun looksLikeDisc(name: String): Boolean =
        name.trim().let { NUMBER_FOLDER.matches(it) || DISC_FOLDER.matches(it) || PART_FOLDER.matches(it) }

    /** The picture to use as the cover when the folder has one: a file named like a cover, else its only picture. */
    fun coverFile(folder: FoundFolder): FoundFile? {
        val images = folder.allImages().sortedWith(compareBy({ it.path.count { c -> c == '/' } }, { it.path }))
        val named = COVER_NAMES.firstNotNullOfOrNull { wanted ->
            images.firstOrNull { it.name.substringBeforeLast('.').lowercase(Locale.ROOT).startsWith(wanted) }
        }
        return named ?: images.singleOrNull()
    }

    fun guessKind(folder: FoundFolder, files: List<TaggedFile>, folderPath: String): LocalKind {
        val isBook = folder.allAudio().any { it.extension == "m4b" } ||
            files.any { f -> AUDIOBOOK_WORDS.any { it in f.tags.genre.lowercase(Locale.ROOT) } } ||
            // The phone's own folder for audiobooks.
            folderPath.split(PATH_SEPARATOR).dropLast(1).any { it.equals("Audiobooks", ignoreCase = true) }
        return if (isBook) LocalKind.AUDIOBOOK else LocalKind.AUDIO
    }

    /** The album most of the files share, else the folder's name. */
    fun showTitle(folderName: String, files: List<TaggedFile>): String =
        shared(files) { it.album } ?: folderName.replace('_', ' ').trim().ifBlank { folderName }

    fun showAuthor(files: List<TaggedFile>): String = shared(files) { it.author }.orEmpty()

    private fun shared(files: List<TaggedFile>, of: (FileTags) -> String): String? {
        val (value, count) = files.map { of(it.tags).trim() }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        return value.takeIf { count * 2 > files.size }
    }

    /**
     * Each file's title: its own title tag, unless that is empty or several files share it (many audiobooks carry the
     * book's name in every file), where the file name says more.
     */
    fun titles(files: List<TaggedFile>, showTitle: String): Map<String, String> {
        val used = files.groupingBy { it.tags.title.trim().lowercase(Locale.ROOT) }.eachCount()
        return files.associate { f ->
            val tag = f.tags.title.trim()
            val clear = tag.isNotEmpty() && used[tag.lowercase(Locale.ROOT)] == 1 &&
                (files.size == 1 || !tag.equals(showTitle, ignoreCase = true))
            f.file.path to if (clear) tag else titleFromName(f.file.name)
        }
    }

    /** "03 - The_Speckled_Band.mp3" → "The Speckled Band"; "03.mp3" stays "03". */
    fun titleFromName(name: String): String {
        val base = name.substringBeforeLast('.', name).replace('_', ' ').trim()
        return LEADING_NUMBER.replaceFirst(base, "").trim().ifBlank { base }
    }

    /** The files in the order they play. */
    fun inOrder(files: List<TaggedFile>, order: LocalOrder): List<TaggedFile> {
        val byName = files.sortedWith { a, b -> comparePaths(a.file.path, b.file.path) }
        if (order == LocalOrder.NAME) return byName
        // Track numbers count only when every file has one and no two files claim the same place. Otherwise a few
        // odd tags would shuffle the whole book, and the file names are the safer guide.
        if (files.any { (it.tags.track ?: 0) <= 0 }) return byName
        val discs: Map<String, Int> = if (files.all { (it.tags.disc ?: 0) > 0 }) {
            files.associate { it.file.path to it.tags.disc!! }
        } else {
            val folders = byName.map { it.file.parent }.distinct()
            files.associate { it.file.path to folders.indexOf(it.file.parent) }
        }
        val places = files.map { discs.getValue(it.file.path) to it.tags.track!! }
        if (places.distinct().size != places.size) return byName
        return byName.sortedWith(compareBy({ discs.getValue(it.file.path) }, { it.tags.track }))
    }

    /** A to Z, folder by folder, with numbers in number order: "Chapter 2" comes before "Chapter 10". */
    fun comparePaths(a: String, b: String): Int {
        val left = a.split('/')
        val right = b.split('/')
        for (i in 0 until minOf(left.size, right.size)) {
            val c = compareNatural(left[i], right[i])
            if (c != 0) return c
        }
        return left.size - right.size
    }

    private fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                val si = i
                val sj = j
                while (i < a.length && a[i].isDigit()) i++
                while (j < b.length && b[j].isDigit()) j++
                val x = a.substring(si, i).trimStart('0')
                val y = b.substring(sj, j).trimStart('0')
                if (x.length != y.length) return x.length - y.length
                val c = x.compareTo(y)
                if (c != 0) return c
            } else {
                val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        return if (rest != 0) rest else a.compareTo(b)
    }

    /** Between folder names where a path is shown. */
    const val PATH_SEPARATOR = " › "
}

/** What a second look at a folder found, compared with what HushPod has. */
data class FolderChanges(
    val added: List<FoundFile>,
    /** Known files: their stored path → where they are now. A renamed file keeps its place and its progress. */
    val kept: Map<String, FoundFile>,
    val removed: Set<String>
)

object LocalFolderDiff {
    /** @param known stored path → size in bytes. */
    fun compare(known: Map<String, Long>, found: List<FoundFile>): FolderChanges {
        val foundByPath = found.associateBy { it.path }
        val kept = HashMap<String, FoundFile>()
        for (path in known.keys) foundByPath[path]?.let { kept[path] = it }

        // A file that's gone and a new one of exactly the same size is the same file under another name, as long as
        // the size points to one of each.
        val gone = known.filterKeys { it !in kept }.filterValues { it > 0L }
        val new = found.filter { it.path !in known }
        for ((size, paths) in gone.entries.groupBy({ it.value }, { it.key })) {
            val match = new.filter { it.size == size }
            if (paths.size == 1 && match.size == 1) kept[paths.single()] = match.single()
        }
        val placed = kept.values.mapTo(HashSet()) { it.path }
        return FolderChanges(
            added = found.filter { it.path !in placed },
            kept = kept,
            removed = known.keys - kept.keys
        )
    }
}
