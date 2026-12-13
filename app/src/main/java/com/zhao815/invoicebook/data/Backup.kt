package com.zhao815.invoicebook.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 整个数据文件夹打成一个 ZIP。这是「手机丢了 / 换手机」唯一的一条命。
 */
object Backup {

    private const val TAG = "InvoiceBookBackup"

    fun export(context: Context, target: Uri): Boolean {
        return try {
            val out = context.contentResolver.openOutputStream(target) ?: return false
            out.use { os ->
                ZipOutputStream(os).use { zip ->
                    val files = Store.root.walkTopDown().filter { it.isFile }
                    for (f in files) {
                        val rel = f.relativeTo(Store.root).path.replace(File.separatorChar, '/')
                        zip.putNextEntry(ZipEntry(rel))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
            true
        } catch (e: Exception) {
            android.util.Log.e(TAG, "export failed", e)
            false
        }
    }

    /**
     * 返回导入后的发票数；负数表示失败：
     * -1 打不开 / 不是整包，-2 格式版本对不上，-3 落盘失败。
     * 导入前把现有数据复制一份留底，失败可回退。
     */
    fun import(context: Context, source: Uri): Int {
        val tmp = File(context.cacheDir, "import_" + System.currentTimeMillis())
        var backup: File? = null
        try {
            tmp.mkdirs()
            val input = context.contentResolver.openInputStream(source) ?: return -1
            input.use { stream ->
                ZipInputStream(stream).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name.replace('\\', '/')
                        // 按路径段拦「..」，不能按整串 contains——否则合法文件名会被误跳过
                        val unsafe = name.startsWith("/") || name.split('/').any { it == ".." }
                        if (!unsafe) {
                            val dest = File(tmp, name)
                            if (entry.isDirectory) {
                                dest.mkdirs()
                            } else {
                                dest.parentFile?.mkdirs()
                                FileOutputStream(dest).use { dst -> zip.copyTo(dst) }
                            }
                        }
                        zip.closeEntry()
                    }
                }
            }

            val fmt = File(tmp, "format.json")
            if (!fmt.exists()) return -1
            val version = try {
                JSONObject(fmt.readText()).optInt("version", -1)
            } catch (e: Exception) {
                -1
            }
            // 备份版本只要落在已知范围内就收：低版本缺的字段按空读，高版本才是真的认不了
            if (version < 1 || version > Store.FORMAT_VERSION) return -2

            if (Store.root.exists()) {
                // 公共目录（/sdcard）和应用私有目录（/data）不在同一分区，renameTo 一定失败，
                // 只能先复制一份留底再删原件
                val b = File(context.filesDir, "invoicebook_backup_" + System.currentTimeMillis())
                if (!copyDir(Store.root, b)) return -3
                Store.root.deleteRecursively()
                backup = b
            }

            if (!copyDir(tmp, Store.root)) {
                Store.root.deleteRecursively()
                backup?.let { if (it.exists()) copyDir(it, Store.root) }
                return -3
            }
            Store.ensure()
            return Store.listEntries().size
        } catch (e: Exception) {
            android.util.Log.e(TAG, "import failed", e)
            backup?.let { if (it.exists() && !Store.root.exists()) copyDir(it, Store.root) }
            return -3
        } finally {
            if (tmp.exists()) tmp.deleteRecursively()
        }
    }

    /**
     * 逐文件复制。不用 File.copyRecursively：它在目标跨分区 / 目标已存在时的行为不好控，
     * 失败也只给一个 false，不带原因。这里自己走一遍，出错写日志。
     */
    private fun copyDir(src: File, dst: File): Boolean = try {
        src.walkTopDown().forEach { f ->
            val rel = f.relativeTo(src).path
            val target = if (rel.isEmpty()) dst else File(dst, rel)
            if (f.isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                f.inputStream().use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
        }
        true
    } catch (e: Exception) {
        android.util.Log.e(TAG, "copy failed: ${src.absolutePath} -> ${dst.absolutePath}", e)
        false
    }
}
