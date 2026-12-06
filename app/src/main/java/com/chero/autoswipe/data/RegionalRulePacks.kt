package com.chero.autoswipe.data

data class RegionalRulePack(
    val id: String,
    val name: String,
    val regionLabel: String,
    val skipButtonKeywords: List<String>,
    val instantAdBadges: List<String>,
    val readyKeywords: List<String>,
    val adKeywords: List<String>
) {
    val totalWordCount: Int
        get() = skipButtonKeywords.size + instantAdBadges.size + readyKeywords.size + adKeywords.size

    val samplePreview: String
        get() = (instantAdBadges + skipButtonKeywords).distinct().take(3).joinToString(" · ")
}

data class RegionalPackMergeResult(
    val updatedSettings: CheroSettings,
    val newlyAddedCount: Int
)

object RegionalRulePacks {

    val allPacks: List<RegionalRulePack> = listOf(
        RegionalRulePack(
            id = "tl",
            name = "Tagalog / Filipino",
            regionLabel = "Philippines",
            skipButtonKeywords = listOf(
                "laktawan ang ad",
                "laktawan",
                "isara ang ad",
                "isara"
            ),
            instantAdBadges = listOf(
                "naka-sponsor",
                "patalastas"
            ),
            readyKeywords = listOf(
                "mag-swipe pataas",
                "i-swipe pataas",
                "laktawan ang ad",
                "nakuha ang reward"
            ),
            adKeywords = listOf(
                "naka-sponsor",
                "patalastas",
                "i-install ngayon",
                "i-download ngayon",
                "bumili ngayon",
                "matuto pa",
                "manood ng ad"
            )
        ),
        RegionalRulePack(
            id = "id_ms",
            name = "Indonesian / Malay",
            regionLabel = "Indonesia & Malaysia",
            skipButtonKeywords = listOf(
                "lewati iklan",
                "lewati",
                "langkau iklan",
                "langkau",
                "tutup iklan",
                "tutup"
            ),
            instantAdBadges = listOf(
                "bersponsor",
                "ditaja",
                "iklan",
                "promosi"
            ),
            readyKeywords = listOf(
                "geser ke atas",
                "leret ke atas",
                "lewati iklan",
                "hadiah diberikan",
                "ganjaran diperoleh"
            ),
            adKeywords = listOf(
                "bersponsor",
                "ditaja",
                "iklan",
                "pelajari selengkapnya",
                "belanja sekarang",
                "pasang sekarang",
                "unduh sekarang",
                "beli sekarang",
                "tonton iklan"
            )
        ),
        RegionalRulePack(
            id = "vi",
            name = "Vietnamese",
            regionLabel = "Vietnam",
            skipButtonKeywords = listOf(
                "bỏ qua quảng cáo",
                "bỏ qua",
                "đóng quảng cáo",
                "đóng"
            ),
            instantAdBadges = listOf(
                "được tài trợ",
                "quảng cáo"
            ),
            readyKeywords = listOf(
                "vuốt lên để tiếp tục",
                "vuốt lên",
                "bỏ qua quảng cáo",
                "đã nhận phần thưởng"
            ),
            adKeywords = listOf(
                "được tài trợ",
                "quảng cáo",
                "tìm hiểu thêm",
                "mua ngay",
                "cài đặt ngay",
                "tải xuống ngay",
                "xem quảng cáo"
            )
        ),
        RegionalRulePack(
            id = "th",
            name = "Thai",
            regionLabel = "Thailand",
            skipButtonKeywords = listOf(
                "ข้ามโฆษณา",
                "ข้าม",
                "ปิดโฆษณา",
                "ปิด"
            ),
            instantAdBadges = listOf(
                "ได้รับการสนับสนุน",
                "โฆษณา"
            ),
            readyKeywords = listOf(
                "ปัดขึ้นเพื่อดูต่อ",
                "ปัดขึ้น",
                "ข้ามโฆษณา",
                "ได้รับรางวัลแล้ว"
            ),
            adKeywords = listOf(
                "ได้รับการสนับสนุน",
                "โฆษณา",
                "เรียนรู้เพิ่มเติม",
                "ซื้อเลย",
                "ติดตั้งเลย",
                "ดาวน์โหลดเลย",
                "ดูโฆษณา"
            )
        ),
        RegionalRulePack(
            id = "zh",
            name = "Chinese (Simplified & Traditional)",
            regionLabel = "China, Taiwan & HK",
            skipButtonKeywords = listOf(
                "跳过广告",
                "跳過廣告",
                "跳过",
                "跳過",
                "关闭广告",
                "關閉廣告",
                "关闭",
                "關閉"
            ),
            instantAdBadges = listOf(
                "广告",
                "廣告",
                "赞助",
                "贊助",
                "推广",
                "推廣"
            ),
            readyKeywords = listOf(
                "上滑继续观看",
                "上滑继续",
                "上滑繼續",
                "上滑观看下一集",
                "已获得奖励",
                "已獲得獎勵",
                "跳过广告"
            ),
            adKeywords = listOf(
                "广告",
                "廣告",
                "赞助",
                "贊助",
                "推广",
                "推廣",
                "立即下载",
                "立即下載",
                "立即安装",
                "立即安裝",
                "了解更多",
                "立即购买",
                "立即購買",
                "解锁下一集",
                "解鎖下一集"
            )
        ),
        RegionalRulePack(
            id = "es",
            name = "Spanish",
            regionLabel = "Latin America & Spain",
            skipButtonKeywords = listOf(
                "omitir anuncio",
                "saltar anuncio",
                "omitir",
                "saltar",
                "cerrar anuncio",
                "cerrar"
            ),
            instantAdBadges = listOf(
                "patrocinado",
                "publicidad",
                "anuncio",
                "promocionado"
            ),
            readyKeywords = listOf(
                "desliza hacia arriba",
                "deslizar hacia arriba",
                "omitir anuncio",
                "recompensa obtenida"
            ),
            adKeywords = listOf(
                "patrocinado",
                "publicidad",
                "anuncio",
                "más información",
                "comprar ahora",
                "instalar ahora",
                "descargar ahora",
                "ver anuncio"
            )
        )
    )

    fun mergeInto(settings: CheroSettings, pack: RegionalRulePack): RegionalPackMergeResult {
        val (skipMerged, skipAdded) = mergeDistinct(settings.skipButtonKeywords, pack.skipButtonKeywords)
        val (instantMerged, instantAdded) = mergeDistinct(settings.instantAdBadges, pack.instantAdBadges)
        val (readyMerged, readyAdded) = mergeDistinct(settings.readyKeywords, pack.readyKeywords)
        val (adMerged, adAdded) = mergeDistinct(settings.adKeywords, pack.adKeywords)

        val updated = settings.copy(
            skipButtonKeywords = skipMerged,
            instantAdBadges = instantMerged,
            readyKeywords = readyMerged,
            adKeywords = adMerged
        )
        return RegionalPackMergeResult(
            updatedSettings = updated,
            newlyAddedCount = skipAdded + instantAdded + readyAdded + adAdded
        )
    }

    internal fun mergeDistinct(existing: List<String>, incoming: List<String>): Pair<List<String>, Int> {
        val seen = existing.map { it.trim().lowercase() }.toHashSet()
        val result = ArrayList<String>(existing.size + incoming.size)
        result.addAll(existing)
        var added = 0
        for (raw in incoming) {
            val cleaned = raw.trim().lowercase()
            if (cleaned.isNotEmpty() && seen.add(cleaned)) {
                result.add(cleaned)
                added++
            }
        }
        return result to added
    }
}
