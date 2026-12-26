package com.aistra.hail.utils

import net.sourceforge.pinyin4j.PinyinHelper
import java.util.Locale

/** 中文拼音搜索类 */
object PinyinSearch {
    /**
     * 当前语言是中文时使用首字母和全拼进行搜索，满足任一条件则显示在搜索结果中
     * @param raw 需要匹配的原始字符串
     * @param query 输入的字符串
     */
    fun searchPinyinAll(raw: String?, query: String?): Boolean {
        if (query.isNullOrEmpty()) return true
        if (raw.isNullOrEmpty()) return false
        return if (Locale.getDefault().language != Locale.CHINESE.language) false
        else searchCap(raw, query) || searchAllSpell(raw, query)
    }

    /**
     * 根据拼音首字母进行搜索
     * 如搜索“计算器”时只需输入 "jsq"
     */
    private fun searchCap(raw: String, pinyinCap: String): Boolean {
        if (pinyinCap.length > 8) return false // "最强多媒体播放器".length
        for (index in getPinyinInitials(raw)) {
            if (index.contains(pinyinCap, true)) {
                return true
            }
        }
        return false
    }

    /**
     * 根据全部拼音进行搜索
     * 如搜索“计算器”时只需输入 "jisuanqi"
     */
    private fun searchAllSpell(raw: String, pinyinAll: String): Boolean {
        if (pinyinAll.length > 48) return false // "chuang".length * 8
        for (index in getPinyinFullSpell(raw)) {
            if (index.contains(pinyinAll, true)) {
                return true
            }
        }
        return false
    }

    private const val MAX_RESULTS = 64

    fun getPinyinFullSpell(target: String): List<String> {
        if (target.isEmpty()) return emptyList()
        val res = ArrayList<String>()
        getNameCapListPinyinAll(Array(target.length) { "" }, 0, target, res)
        return res
    }

    fun getPinyinInitials(target: String): List<String> {
        if (target.isEmpty()) return emptyList()
        val res = ArrayList<String>()
        getNameCapList(CharArray(target.length), 0, target, res)
        return res
    }

    private fun getNameCapList(
        capList: CharArray, currentIndex: Int, target: String, result: ArrayList<String>
    ) {
        if (result.size >= MAX_RESULTS) return
        val ch = target[currentIndex]
        val arrayOrNull = PinyinHelper.toHanyuPinyinStringArray(ch)
        if (currentIndex == target.length - 1) {
            if (arrayOrNull == null) {
                capList[currentIndex] = ch
                result.add(String(capList))
            } else {
                val initials = arrayOrNull.map { it[0] }.distinct()
                for (item in initials) {
                    if (result.size >= MAX_RESULTS) return
                    capList[currentIndex] = item
                    result.add(String(capList))
                }
            }
        } else {
            if (arrayOrNull == null) {
                capList[currentIndex] = ch
                getNameCapList(capList, currentIndex + 1, target, result)
            } else {
                val initials = arrayOrNull.map { it[0] }.distinct()
                for (item in initials) {
                    if (result.size >= MAX_RESULTS) return
                    capList[currentIndex] = item
                    getNameCapList(capList, currentIndex + 1, target, result)
                }
            }
        }
    }

    private fun getNameCapListPinyinAll(
        fullList: Array<String>, currentIndex: Int, target: String, result: ArrayList<String>
    ) {
        if (result.size >= MAX_RESULTS) return
        val ch = target[currentIndex]
        val arrayOrNull = PinyinHelper.toHanyuPinyinStringArray(ch)
        if (currentIndex == target.length - 1) {
            if (arrayOrNull == null) {
                fullList[currentIndex] = ch.toString()
                result.add(fullList.joinToString(""))
            } else {
                val spells = arrayOrNull.map { it.substring(0, it.length - 1) }.distinct()
                for (item in spells) {
                    if (result.size >= MAX_RESULTS) return
                    fullList[currentIndex] = item
                    result.add(fullList.joinToString(""))
                }
            }
        } else {
            if (arrayOrNull == null) {
                fullList[currentIndex] = ch.toString()
                getNameCapListPinyinAll(fullList, currentIndex + 1, target, result)
            } else {
                val spells = arrayOrNull.map { it.substring(0, it.length - 1) }.distinct()
                for (item in spells) {
                    if (result.size >= MAX_RESULTS) return
                    fullList[currentIndex] = item
                    getNameCapListPinyinAll(fullList, currentIndex + 1, target, result)
                }
            }
        }
    }
}
