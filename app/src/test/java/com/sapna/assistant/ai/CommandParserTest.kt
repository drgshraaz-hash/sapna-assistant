package com.sapna.assistant.ai

import com.sapna.assistant.core.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the offline command parser — SAPNA's rule-based "brain" that
 * runs without the cloud AI. These run on the JVM (no device needed) and cover
 * the Hindi / English / Hinglish intents that most phone actions rely on.
 *
 * Run with:  ./gradlew :app:testDebugUnitTest
 */
class CommandParserTest {

    // --------------------------------------------------------------- structure

    @Test
    fun `wake word is stripped`() {
        val c = CommandParser.parseFirst("Hey Sapna, volume 40 karo")
        assertEquals(Action.SET_VOLUME, c.action)
        assertEquals("40", c.slots["level"])
    }

    @Test
    fun `headline example splits into two commands in order`() {
        val text = "Hey Sapna, Rahul ko WhatsApp par Hi likh do aur YouTube par Arijit Singh ka gaana chalao"
        val cmds = CommandParser.parseAll(text)
        assertEquals(2, cmds.size)

        assertEquals(Action.WHATSAPP_SEND, cmds[0].action)
        assertEquals("Rahul", cmds[0].slots["contact"])
        assertEquals("Hi", cmds[0].slots["message"])
        assertTrue("send must require confirmation", cmds[0].requiresConfirmation)

        assertEquals(Action.YOUTUBE_SEARCH, cmds[1].action)
        assertTrue(cmds[1].slots["query"]!!.contains("Arijit"))
    }

    @Test
    fun `splits on hindi aur and english and`() {
        assertEquals(2, CommandParser.parseAll("volume badhao aur brightness kam karo").size)
        assertEquals(2, CommandParser.parseAll("open instagram and scroll down").size)
    }

    // --------------------------------------------------------------- whatsapp

    @Test
    fun `whatsapp send - rahul ko whatsapp par hi likh do`() {
        val c = CommandParser.parseFirst("Rahul ko WhatsApp par Hi likh do")
        assertEquals(Action.WHATSAPP_SEND, c.action)
        assertEquals("Rahul", c.slots["contact"])
        assertEquals("Hi", c.slots["message"])
        assertTrue(c.requiresConfirmation)
    }

    @Test
    fun `whatsapp send - message bhejo ki`() {
        val c = CommandParser.parseFirst("Priya ko message bhejo ki main ghar aa raha hoon")
        assertEquals(Action.WHATSAPP_SEND, c.action)
        assertEquals("Priya", c.slots["contact"])
        assertEquals("main ghar aa raha hoon", c.slots["message"])
    }

    @Test
    fun `whatsapp call`() {
        val c = CommandParser.parseFirst("WhatsApp par Rahul ko call karo")
        assertEquals(Action.WHATSAPP_CALL, c.action)
        assertEquals("Rahul", c.slots["contact"])
    }

    @Test
    fun `whatsapp share photo`() {
        val c = CommandParser.parseFirst("Amit ko meri photo bhejo")
        assertEquals(Action.WHATSAPP_SHARE_FILE, c.action)
        assertEquals("Amit", c.slots["contact"])
        assertEquals("photo", c.slots["query"])
        assertTrue(c.requiresConfirmation)
    }

    // --------------------------------------------------------------- youtube / music

    @Test
    fun `youtube search keeps the song artist`() {
        val c = CommandParser.parseFirst("YouTube par Arijit Singh ka gaana chalao")
        assertEquals(Action.YOUTUBE_SEARCH, c.action)
        assertTrue(c.slots["query"]!!.contains("Arijit"))
    }

    @Test
    fun `open youtube when no query`() {
        val c = CommandParser.parseFirst("youtube kholo")
        assertEquals(Action.OPEN_APP, c.action)
        assertEquals("youtube", c.slots["app"])
    }

    @Test
    fun `local song playback`() {
        val c = CommandParser.parseFirst("Kesariya song play karo")
        assertEquals(Action.PLAY_LOCAL_SONG, c.action)
        assertTrue(c.slots["query"]!!.contains("esariya"))
    }

    @Test
    fun `transport controls`() {
        assertEquals(Action.PAUSE_MUSIC, CommandParser.parseFirst("pause karo").action)
        assertEquals(Action.PAUSE_MUSIC, CommandParser.parseFirst("gaana roko").action)
        assertEquals(Action.NEXT_TRACK, CommandParser.parseFirst("agla gaana chalao").action)
        assertEquals(Action.NEXT_TRACK, CommandParser.parseFirst("अगला गाना").action)
        assertEquals(Action.PREV_TRACK, CommandParser.parseFirst("pichla gaana chalao").action)
        assertEquals(Action.STOP_MUSIC, CommandParser.parseFirst("music band karo").action)
    }

    // --------------------------------------------------------------- system

    @Test
    fun `volume up down set and mute`() {
        assertEquals(Action.VOLUME_UP, CommandParser.parseFirst("volume badha do").action)
        assertEquals(Action.VOLUME_DOWN, CommandParser.parseFirst("volume kam karo").action)
        assertEquals(Action.VOLUME_MUTE, CommandParser.parseFirst("volume mute karo").action)
        val set = CommandParser.parseFirst("volume 40 karo")
        assertEquals(Action.SET_VOLUME, set.action)
        assertEquals("40", set.slots["level"])
    }

    @Test
    fun `brightness up down and set`() {
        assertEquals(Action.BRIGHTNESS_UP, CommandParser.parseFirst("brightness badha do").action)
        assertEquals(Action.BRIGHTNESS_DOWN, CommandParser.parseFirst("brightness kam karo").action)
        val set = CommandParser.parseFirst("brightness 70 set karo")
        assertEquals(Action.BRIGHTNESS_SET, set.action)
        assertEquals("70", set.slots["level"])
    }

    @Test
    fun `wifi and bluetooth toggle`() {
        assertEquals(Action.WIFI_ON, CommandParser.parseFirst("wifi on karo").action)
        assertEquals(Action.WIFI_OFF, CommandParser.parseFirst("wifi band karo").action)
        assertEquals(Action.BLUETOOTH_ON, CommandParser.parseFirst("bluetooth on karo").action)
    }

    @Test
    fun `lock screen and read notifications`() {
        assertEquals(Action.LOCK_SCREEN, CommandParser.parseFirst("phone lock karo").action)
        assertEquals(Action.READ_NOTIFICATIONS, CommandParser.parseFirst("kya message aaya").action)
    }

    // --------------------------------------------------------------- navigation / ui

    @Test
    fun `navigation commands`() {
        assertEquals(Action.HOME, CommandParser.parseFirst("home jao").action)
        assertEquals(Action.BACK, CommandParser.parseFirst("back").action)
        assertEquals(Action.RECENTS, CommandParser.parseFirst("recents").action)
    }

    @Test
    fun `scroll commands`() {
        assertEquals(Action.SCROLL_DOWN, CommandParser.parseFirst("scroll down karo").action)
        assertEquals(Action.SCROLL_UP, CommandParser.parseFirst("upar scroll karo").action)
    }

    @Test
    fun `click and type`() {
        val click = CommandParser.parseFirst("Instagram par click karo")
        assertEquals(Action.CLICK_TEXT, click.action)
        assertEquals("Instagram", click.slots["text"])

        val type = CommandParser.parseFirst("type hello world")
        assertEquals(Action.TYPE_TEXT, type.action)
        assertEquals("hello world", type.slots["text"])
    }

    @Test
    fun `web search`() {
        val c = CommandParser.parseFirst("google best phone in india")
        assertEquals(Action.SEARCH_WEB, c.action)
        assertEquals("best phone in india", c.slots["query"])
    }

    @Test
    fun `open and close app`() {
        val open = CommandParser.parseFirst("Instagram kholo")
        assertEquals(Action.OPEN_APP, open.action)
        assertEquals("Instagram", open.slots["app"])

        val close = CommandParser.parseFirst("Instagram band karo")
        assertEquals(Action.CLOSE_APP, close.action)
        assertEquals("Instagram", close.slots["app"])
    }

    // --------------------------------------------------------------- files

    @Test
    fun `file actions`() {
        val del = CommandParser.parseFirst("delete report.pdf")
        assertEquals(Action.DELETE_FILE, del.action)
        assertEquals("report.pdf", del.slots["query"])
        assertTrue(del.requiresConfirmation)

        val folder = CommandParser.parseFirst("create folder MyFiles")
        assertEquals(Action.CREATE_FOLDER, folder.action)
        assertEquals("MyFiles", folder.slots["name"])

        val open = CommandParser.parseFirst("open notes.pdf")
        assertEquals(Action.OPEN_FILE, open.action)
        assertEquals("notes.pdf", open.slots["query"])
    }

    // --------------------------------------------------------------- safety

    @Test
    fun `emergency stop`() {
        assertEquals(Action.EMERGENCY_STOP, CommandParser.parseFirst("Sapna Stop").action)
        assertEquals(Action.EMERGENCY_STOP, CommandParser.parseFirst("Sapna ruk jao").action)
        assertEquals(Action.EMERGENCY_STOP, CommandParser.parseFirst("stop").action)
        assertEquals(Action.EMERGENCY_STOP, CommandParser.parseFirst("ruko").action)
    }

    @Test
    fun `yes and no confirmation`() {
        assertEquals(Action.CONFIRM_YES, CommandParser.parseFirst("haan").action)
        assertEquals(Action.CONFIRM_YES, CommandParser.parseFirst("yes").action)
        assertEquals(Action.CONFIRM_NO, CommandParser.parseFirst("nahi").action)
    }

    @Test
    fun `unknown sentence falls back to chat`() {
        assertEquals(Action.CHAT, CommandParser.parseFirst("tum kaise ho sapna").action)
    }

    // --------------------------------------------------------------- numbers

    @Test
    fun `number parsing digits and hindi words`() {
        assertEquals(40, CommandParser.parseNumber("volume 40"))
        assertEquals(20, CommandParser.parseNumber("bees"))
        assertEquals(70, CommandParser.parseNumber("सत्तर"))
        assertEquals(null, CommandParser.parseNumber("kuch nahi"))
    }
}
