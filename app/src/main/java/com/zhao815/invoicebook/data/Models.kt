package com.zhao815.invoicebook.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一个条目 = 一张发票（可带行程单等附属文件）+ 一列自己填的框。
 *
 * 字段就是用户说的那几样：抬头、对方、对方信息、干什么、时间、从哪到哪、金额、报销、备注。
 * 不做类型联动——「从哪到哪」这种框，火车飞机打车就填，其他的空着就行。
 *
 * 抬头 = 开票抬头（购买方），不是开票方。用户自己填公司名。
 * files = 发票文件本身；extras = 行程单这类附属件（打车票常配一张行程单）。
 * amount 存原文字符串，不存 Double——金额一旦进浮点就会在统计里差几分钱。
 */
class Entry(
    var id: String = "",
    var head: String = "",         // 开票抬头（开给谁）
    var party: String = "",        // 对方（开票方）：中国铁路/南方航空/滴滴打车
    var partyInfo: String = "",    // 对方信息：税号、具体单位等，自由填
    var purpose: String = "",      // 干什么的：飞机/火车/打车/餐饮/住宿/自己填
    var datetime: String = "",     // 时间
    var route: String = "",        // 从哪到哪（一行，可空）
    var amount: String = "",       // 金额，原文
    var reimbursed: Boolean = false, // 是否已报销
    var note: String = "",         // 备注，自己填
    var tags: MutableList<String> = mutableListOf(),
    var files: MutableList<String> = mutableListOf(),   // 发票文件
    var extras: MutableList<String> = mutableListOf(),  // 行程单等附属文件
    var sourceTitle: String = "",  // 导入时的原文件名
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("head", head)
        o.put("party", party)
        o.put("partyInfo", partyInfo)
        o.put("purpose", purpose)
        o.put("datetime", datetime)
        o.put("route", route)
        o.put("amount", amount)
        o.put("reimbursed", reimbursed)
        o.put("note", note)
        o.put("sourceTitle", sourceTitle)
        o.put("tags", JSONArray().also { a -> tags.forEach { a.put(it) } })
        o.put("files", JSONArray().also { a -> files.forEach { a.put(it) } })
        o.put("extras", JSONArray().also { a -> extras.forEach { a.put(it) } })
        o.put("createdAt", createdAt)
        o.put("updatedAt", updatedAt)
        return o
    }

    fun clone(): Entry = fromJson(toJson())

    /** 金额转数值，空串/乱填都当 0，绝不拖垮统计。 */
    fun amountValue(): Double =
        amount.trim().replace("¥", "").replace(",", "").trim().toDoubleOrNull() ?: 0.0

    /** 金额填得能看懂吗——只用来提示，不拦保存。 */
    fun amountLooksValid(): Boolean =
        amount.isBlank() || amount.trim().replace("¥", "").replace(",", "").trim().toDoubleOrNull() != null

    /** 从时间里抠出 yyyy-MM 用于「本月」统计；抠不出来就不算本月。 */
    fun monthKey(): String {
        val m = Regex("(\\d{4})[-年/](\\d{1,2})").find(datetime.trim()) ?: return ""
        return String.format("%04d-%02d", m.groupValues[1].toIntOrNull() ?: 0, m.groupValues[2].toIntOrNull() ?: 0)
    }

    /**
     * 列表上那一行标题。抬头是用户自己公司，每张都一样，拿它当标题会全都重名；
     * 所以优先用「对方 · 用途」（中国铁路 · 火车），没有就退回原件名。
     */
    fun displayTitle(): String {
        val p = party.trim()
        val u = purpose.trim()
        return when {
            p.isNotEmpty() && u.isNotEmpty() -> "$p · $u"
            p.isNotEmpty() -> p
            u.isNotEmpty() -> u
            sourceTitle.isNotBlank() -> sourceTitle
            head.isNotBlank() -> head
            else -> "未命名"
        }
    }

    /** 有任何内容吗——用来判断「新建后什么也没填」要不要弹未保存提示。 */
    fun hasContent(): Boolean = hasFieldContent() || files.isNotEmpty() || extras.isNotEmpty()

    /** 只算手填的框，不算附件——刚导入的票没填任何东西，取消时不该弹提示。 */
    fun hasFieldContent(): Boolean =
        head.isNotBlank() || party.isNotBlank() || partyInfo.isNotBlank() || purpose.isNotBlank() ||
            datetime.isNotBlank() || route.isNotBlank() || amount.isNotBlank() || note.isNotBlank() ||
            tags.isNotEmpty()

    fun allFiles(): List<String> = files + extras

    companion object {
        /** 常用的「干什么」候选，点一下就填进用途框，也允许自己打别的。 */
        val PURPOSE_HINTS = listOf("飞机", "火车", "打车", "餐饮", "住宿", "采购")

        /** 常用的开票方候选。 */
        val PARTY_HINTS = listOf("中国铁路", "南方航空", "滴滴打车")

        fun fromJson(o: JSONObject): Entry {
            val e = Entry()
            e.id = o.optString("id", "")
            e.head = o.optString("head", "")
            e.party = o.optString("party", "")
            e.partyInfo = o.optString("partyInfo", "")
            e.purpose = o.optString("purpose", "")
            e.datetime = o.optString("datetime", "")
            e.route = o.optString("route", "")
            e.amount = o.optString("amount", "")
            e.reimbursed = o.optBoolean("reimbursed", false)
            e.note = o.optString("note", "")
            e.sourceTitle = o.optString("sourceTitle", "")
            val tags = o.optJSONArray("tags")
            if (tags != null) {
                for (i in 0 until tags.length()) {
                    val s = tags.optString(i, "").trim()
                    if (s.isNotEmpty() && !e.tags.contains(s)) e.tags.add(s)
                }
            }
            val arr = o.optJSONArray("files")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "")
                    if (s.isNotEmpty()) e.files.add(s)
                }
            }
            val ex = o.optJSONArray("extras")
            if (ex != null) {
                for (i in 0 until ex.length()) {
                    val s = ex.optString(i, "")
                    if (s.isNotEmpty()) e.extras.add(s)
                }
            }
            e.createdAt = o.optLong("createdAt", System.currentTimeMillis())
            e.updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
            return e
        }
    }
}
