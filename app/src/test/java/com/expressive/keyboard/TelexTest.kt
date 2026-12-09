package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class TelexTest {

    @Test
    fun delayedWAfterFinalConsonants_issue29() {
        assertEquals("trường", Telex.compose("truongwf"))
        assertEquals("nước", Telex.compose("nuocws"))
        assertEquals("dược", Telex.compose("duocwj"))
        assertEquals("được", Telex.compose("dduocwj"))
        assertEquals("được", Telex.compose("duocdwj"))
        assertEquals("hướng", Telex.compose("huongws"))
        assertEquals("người", Telex.compose("nguoiwf"))
        assertEquals("cược", Telex.compose("cuocwj"))
        assertEquals("mướn", Telex.compose("muonws"))
        assertEquals("ăng", Telex.compose("angw"))
        assertEquals("trăm", Telex.compose("tramw"))
        assertEquals("nắm", Telex.compose("namws"))
        assertEquals("lănh", Telex.compose("lanhw"))
        assertEquals("ănh", Telex.compose("anwh"))
        assertEquals("bằn", Telex.compose("banwf"))
    }

    @Test
    fun delayedWWithToneFirstAndSpecialOnsets() {
        assertEquals("trường", Telex.compose("truongfw"))
        assertEquals("nước", Telex.compose("nuocsw"))
        assertEquals("người", Telex.compose("nguoifw"))
        assertEquals("hoặc", Telex.compose("hoacjw"))
        assertEquals("hoặc", Telex.compose("hoacwj"))
        assertEquals("xoắn", Telex.compose("xoanws"))
        assertEquals("cửa", Telex.compose("cuawr"))
        assertEquals("cửa", Telex.compose("cuarw"))
        assertEquals("gửi", Telex.compose("guiwr"))
        assertEquals("gửi", Telex.compose("guirw"))
        assertEquals("lưu", Telex.compose("luuw"))
        assertEquals("giường", Telex.compose("giuongwf"))
        assertEquals("quơ", Telex.compose("quow"))
        assertEquals("quớc", Telex.compose("quocws"))
        assertEquals("quăn", Telex.compose("quanw"))
    }

    @Test
    fun uowAndWowToneOnO_issue50() {
        assertEquals("ươ", Telex.compose("uow"))
        assertEquals("ườ", Telex.compose("uowf"))
        assertEquals("ười", Telex.compose("uowfi"))
        assertEquals("ườ", Telex.compose("uofw"))
        assertEquals("ươ", Telex.compose("wow"))
        assertEquals("ườ", Telex.compose("wowf"))
        assertEquals("ười", Telex.compose("wowfi"))
        assertEquals("người", Telex.compose("ngwowfi"))
        assertEquals("người", Telex.compose("nguowfi"))
        assertEquals("người", Telex.compose("nguowif"))
    }

    @Test
    fun doubleTapUndo_issue50() {
        // Standalone w -> ư, ww -> w (preserving case)
        assertEquals("ư", Telex.compose("w"))
        assertEquals("w", Telex.compose("ww"))
        assertEquals("ww", Telex.compose("www"))
        assertEquals("Ư", Telex.compose("W"))
        assertEquals("W", Telex.compose("Ww"))
        assertEquals("W", Telex.compose("WW"))
        assertEquals("nư", Telex.compose("nw"))
        assertEquals("nw", Telex.compose("nww"))

        // Vowel + w undo
        assertEquals("uw", Telex.compose("uww"))
        assertEquals("ow", Telex.compose("oww"))
        assertEquals("aw", Telex.compose("aww"))
        assertEquals("uow", Telex.compose("uoww"))
        assertEquals("ưow", Telex.compose("woww"))
        assertEquals("nuocw", Telex.compose("nuocww"))
        assertEquals("angw", Telex.compose("angww"))

        // Circumflex & dd undo
        assertEquals("â", Telex.compose("aa"))
        assertEquals("aa", Telex.compose("aaa"))
        assertEquals("ê", Telex.compose("ee"))
        assertEquals("ee", Telex.compose("eee"))
        assertEquals("ô", Telex.compose("oo"))
        assertEquals("oo", Telex.compose("ooo"))
        assertEquals("đ", Telex.compose("dd"))
        assertEquals("dd", Telex.compose("ddd"))

        // Tone undo & z removal
        assertEquals("á", Telex.compose("as"))
        assertEquals("as", Telex.compose("ass"))
        assertEquals("ass", Telex.compose("asss"))
        assertEquals("a", Telex.compose("asz"))
        assertEquals("az", Telex.compose("az"))
        assertEquals("à", Telex.compose("asf"))
    }

    @Test
    fun vietnameseTonePlacementAndRepositioning() {
        assertEquals("hòa", Telex.compose("hoaf"))
        assertEquals("hóa", Telex.compose("hoas"))
        assertEquals("hoàn", Telex.compose("hoafn"))
        assertEquals("quả", Telex.compose("quar"))
        assertEquals("quý", Telex.compose("quys"))
        assertEquals("tiếng", Telex.compose("tieengs"))
        assertEquals("tiếng", Telex.compose("tienges"))
        assertEquals("người", Telex.compose("nguoiwf"))
        assertEquals("nước", Telex.compose("nuocws"))
        assertEquals("trường", Telex.compose("truongwf"))
        assertEquals("tuổi", Telex.compose("tuooir"))
        assertEquals("tuổi", Telex.compose("tuoior"))
        assertEquals("mười", Telex.compose("muoiwf"))
        assertEquals("của", Telex.compose("cuar"))
        assertEquals("mùa", Telex.compose("muaf"))
        assertEquals("khuỷu", Telex.compose("khuyur"))
        assertEquals("tối", Telex.compose("toiso"))
        assertEquals("tối", Telex.compose("toios"))
        assertEquals("gì", Telex.compose("gif"))
        assertEquals("giá", Telex.compose("gias"))
        assertEquals("già", Telex.compose("gifa"))
    }

    @Test
    fun uppercaseAndTitleCase() {
        assertEquals("Trường", Telex.compose("Truongwf"))
        assertEquals("TRƯỜNG", Telex.compose("TRUONGWF"))
        assertEquals("Nước", Telex.compose("Nuocws"))
        assertEquals("NƯỚC", Telex.compose("NUOCWS"))
        assertEquals("Được", Telex.compose("Dduocwj"))
        assertEquals("ĐƯỢC", Telex.compose("DDUOCWJ"))
        assertEquals("Người", Telex.compose("Nguoiwf"))
        assertEquals("NGƯỜI", Telex.compose("NGUOIWF"))
        assertEquals("Ườ", Telex.compose("Wowf"))
        assertEquals("ƯỜ", Telex.compose("WOWF"))
        assertEquals("Ười", Telex.compose("Uowfi"))
        assertEquals("ƯỜI", Telex.compose("UOWFI"))
    }
}
