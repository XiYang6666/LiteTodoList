package top.xiyang6666.lite_todo_list.server

import top.xiyang6666.lite_todo_list.core.storage.TextStateStorage
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE

/** Share one storage instance per file within a single process. */
class AtomicFileStateStorage(path: Path) : TextStateStorage {
    private val file = path.toAbsolutePath().normalize()

    @Synchronized
    override fun read(): String? = if (Files.notExists(file)) null else Files.readString(file)

    @Synchronized
    override fun update(transform: (String?) -> String): String {
        val current = read()
        val next = transform(current)
        if (next == current) return next
        Files.createDirectories(file.parent)
        val temporary = Files.createTempFile(file.parent, "lite-todo-", ".tmp")
        try {
            FileChannel.open(temporary, WRITE).use { channel ->
                val bytes = ByteBuffer.wrap(next.toByteArray(Charsets.UTF_8))
                while (bytes.hasRemaining()) channel.write(bytes)
                channel.force(true)
            }
            Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        return next
    }
}
