package com.zhao815.invoicebook.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 数据只有一份，放公共 Documents/发票本。用户能在文件管理器里点开、整套复制：
 *   format.json          格式版本
 *   entries/<id>.json    每个条目一个文件
 *   files/               附件（PDF / OFD / 图片 / 任意格式）平铺
 * 换手机拷整个文件夹，或用备份导出/导入 ZIP。
 */
object Store {

    const val FORMAT_VERSION = 6   // v6：加「行程单」这类附属文件（extras），旧数据自动兼容

    val publicRoot: File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        "发票本"
    )

    lateinit var root: File
        private set

    fun hasPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

    val entriesDir: File get() = File(root, "entries")
    val filesDir: File get() = File(root, "files")
    val formatFile: File get() = File(root, "format.json")

    fun init(context: Context) {
        root = publicRoot
        if (!hasPermission(context)) return
        ensure()
    }

    fun ensure() {
        entriesDir.mkdirs()
        filesDir.mkdirs()
        // 版本记号落后就更新到当前版：结构加字段是向后兼容的（旧 JSON 缺的字段按空读），
        // 不更新会让「自己导出的备份恢复不了」（备份带旧版本号，新版本校验不通过）。
        if (formatVersion() != FORMAT_VERSION) {
            formatFile.writeText(JSONObject().put("version", FORMAT_VERSION).toString())
        }
    }

    fun formatVersion(): Int = try {
        JSONObject(formatFile.readText()).optInt("version", -1)
    } catch (e: Exception) {
        -1
    }

    /** 按日期倒序；没日期的排最后，内部按更新时间。 */
    fun listEntries(): List<Entry> {
        val files = entriesDir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?: return emptyList()
        val out = mutableListOf<Entry>()
        for (f in files) {
            try {
                out.add(Entry.fromJson(JSONObject(f.readText())))
            } catch (e: Exception) {
                // 单个文件坏了不拖垮整个列表
            }
        }
        return out.sortedWith(
            compareByDescending<Entry> { it.datetime }
                .thenByDescending { it.updatedAt }
        )
    }

    fun get(id: String): Entry? = try {
        val f = File(entriesDir, "$id.json")
        if (f.exists()) Entry.fromJson(JSONObject(f.readText())) else null
    } catch (e: Exception) {
        null
    }

    fun save(e: Entry) {
        ensure()
        if (e.id.isEmpty()) e.id = UUID.randomUUID().toString()
        e.updatedAt = System.currentTimeMillis()
        val target = File(entriesDir, "${e.id}.json")
        val tmp = File(entriesDir, "${e.id}.json.tmp")
        // 先写临时文件再整体替换，防止写到一半断电留下半个 JSON
        tmp.writeText(e.toJson().toString())
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    /** 删除一个条目，同时删掉它独有的附件（发票文件和行程单）。 */
    fun delete(e: Entry) {
        File(entriesDir, "${e.id}.json").delete()
        for (name in e.allFiles()) File(filesDir, name).delete()
    }

    fun file(name: String?): File? =
        if (name.isNullOrBlank()) null else File(filesDir, name).takeIf { it.isFile }

    /** 已有标签，给编辑页做快捷按钮。 */
    fun allTags(): List<String> = listEntries()
        .flatMap { it.tags }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()

    /** 最近用过的抬头，做成快捷按钮——同一家公司每次都打一遍太麻烦。 */
    fun headSuggestions(limit: Int = 4): List<String> = listEntries()
        .sortedByDescending { it.updatedAt }
        .map { it.head.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(limit)

    /** 最近用过的开票方。 */
    fun partySuggestions(limit: Int = 5): List<String> = listEntries()
        .sortedByDescending { it.updatedAt }
        .map { it.party.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(limit)

    /**
     * 从系统选择器拿到的文件复制进 files/，返回 (新文件名, 原名) 对。
     * 保留用户自己起的名字；重名就加 -2、-3，不覆盖原件。
     */
    fun importFiles(context: Context, uris: List<Uri>): List<Pair<String, String>> {
        ensure()
        val out = mutableListOf<Pair<String, String>>()
        for (uri in uris) {
            try {
                val original = displayName(context, uri) ?: "发票"
                val name = uniqueName(sanitize(original))
                val dest = File(filesDir, name)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                if (dest.exists()) out.add(name to original)
            } catch (e: Exception) {
                // 单个文件读不了就跳过，不中断其余导入
            }
        }
        return out
    }

    /** 去掉路径分隔符和非法字符，避免写进子目录或覆盖特殊文件。 */
    private fun sanitize(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
        val clean = base.trim().replace(Regex("[/\\\\:*?\"<>|\\r\\n\\t]"), "_")
        return if (clean.isEmpty() || clean == "." || clean == "..") "发票" else clean
    }

    private fun uniqueName(base: String): String {
        val target = File(filesDir, base)
        if (!target.exists()) return base
        val dot = base.lastIndexOf('.')
        val stem = if (dot > 0) base.substring(0, dot) else base
        val ext = if (dot > 0) base.substring(dot) else ""
        var i = 2
        while (true) {
            val candidate = "$stem-$i$ext"
            if (!File(filesDir, candidate).exists()) return candidate
            i++
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        var result: String? = null
        cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) result = it.getString(idx)
            }
        }
        result
    } catch (e: Exception) {
        null
    }
}
