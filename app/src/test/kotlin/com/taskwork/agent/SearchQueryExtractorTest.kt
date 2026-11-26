package com.taskwork.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchQueryExtractorTest {

    @Test
    fun `quoted chinese target after input box placeholder`() {
        assertEquals(
            "南宁东站",
            SearchQueryExtractor.fromTask("打开百度地图 App，在搜索框中输入“南宁东站”")
        )
    }

    @Test
    fun `quoted chinese target after search`() {
        assertEquals("孙笑川吧", SearchQueryExtractor.fromTask("搜索“孙笑川吧”"))
    }

    @Test
    fun `quoted english target after search for`() {
        assertEquals("weather", SearchQueryExtractor.fromTask("Search for \"weather\""))
    }

    @Test
    fun `english settings query`() {
        assertEquals(
            "battery",
            SearchQueryExtractor.fromTask("Open Settings and search for battery")
        )
    }

    @Test
    fun `colon form`() {
        assertEquals("Wi-Fi", SearchQueryExtractor.fromTask("在设置里搜索：Wi-Fi"))
    }

    @Test
    fun `space form`() {
        assertEquals("南宁东站", SearchQueryExtractor.fromTask("搜索 南宁东站"))
    }

    @Test
    fun `trailing action is removed`() {
        assertEquals("南宁东站", SearchQueryExtractor.fromTask("搜索南宁东站并打开"))
    }

    @Test
    fun `input box prefix is stripped`() {
        assertEquals("南宁东站", SearchQueryExtractor.fromTask("搜索框输入：南宁东站"))
    }

    @Test
    fun `no query returns null`() {
        assertNull(SearchQueryExtractor.fromTask("请打开设置，不要搜索"))
    }
}