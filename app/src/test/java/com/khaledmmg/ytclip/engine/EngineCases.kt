/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip.engine

import kotlin.random.Random

/** One call of an engine function: its name and its arguments, in the order the function takes them. */
class EngineCase(val fn: String, val args: List<Any?>)

/**
 * The inputs the engine is checked with: edge cases picked by hand and, around them, variations
 * built from a fixed seed, so that every run uses the same inputs. The same inputs go to the Kotlin
 * reference and to the Rust port (see `EngineParityTest`).
 */
object EngineCases {
    private const val SEED = 20261203
    private const val RANDOM = 300

    /** Every case, function by function. */
    val all: List<EngineCase> by lazy { build() }

    /**
     * True when an argument holds a surrogate without its pair. The bridge cannot carry such text,
     * so the engine answers those calls from Kotlin.
     */
    fun unpaired(args: List<Any?>): Boolean = args.any { a ->
        when (a) {
            is String -> unpaired(a)
            is List<*> -> a.any { it is String && unpaired(it) }
            else -> false
        }
    }

    private fun unpaired(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.isHighSurrogate()) {
                if (i + 1 >= s.length || !s[i + 1].isLowSurrogate()) return true
                i++
            } else if (c.isLowSurrogate()) {
                return true
            }
            i++
        }
        return false
    }

    // ---- Pools --------------------------------------------------------------------------------

    private const val ODD =
        "abzABZ019.-:/\\?#[]@%&=_ \t\n\r\u000B\u000C\"'<>|+*~$!(),;\u0000\u001F\u007F\u0080\u00A0\u00E9\u0130\u0131\u017F\u2003\u2028\u212A\u4E2D\uFFFD\uD83D\uDE00"
    private val SPACES =
        listOf(" ", "\t", "\n", "\r", "\u000B", "\u000C", "\u0000", "\u001C", "\u00A0", "\u2003", "\u2028", "\u3000")
    private val INTS = listOf(
        0, 1, -1, 30, 31, 59, 60, 61, 3599, 3600, 3601, 86399, 86400, 1000000, Int.MAX_VALUE, Int.MIN_VALUE,
        Int.MAX_VALUE - 1, Int.MIN_VALUE + 1, 999, 1000, 1001, 1049, 1050, 1051, 1149, 1150, 1151, 1249, 1250, 1251,
        9950, 9999, 10000, 10049, 10050, 12345, 99999, 100000, 999999, 123456, 500, 1500, 2500, 720, 1080, 1440, 2160,
        24, 25, 50, 120, -1000, -3600, -3599, -65, -61, -60, -59, -2
    )
    private val LONGS = listOf(
        0, 1, -1, 1023, 1024, 1025, 1075, 1076, 1152, 1279, 1280, 1281, 2560, 2688, 2944, 4224, 4480, 11520, 11776,
        65536, 51380, 52428, 1048575, 1048576, 1048577, 1101004, 1101005, 1153434, 1179648, 1205862, 1310720, 2306867,
        2359296, 2411725, 2464154, 2516582, 2752512, 3014656, 4325376, 4587520,
        1073741823, 1073741824, 1073741825, 1127428915, 1207959552, 1234803098, 1342177280, 1610612736, 2415919104,
        2523283046, 2818572288, 3087007744, 4429185024, 4697620480,
        Long.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE - 1, 1L shl 53, (1L shl 53) + 1, 1L shl 62, 1L shl 40,
        4294967296L, 1099511627776L, 1L shl 50, 123456789L
    )
    private val HOSTS = listOf(
        "youtube.com", "www.youtube.com", "m.youtube.com", "www.m.youtube.com", "m.www.youtube.com", "wwwx", "m.x",
        "youtu.be", "example.co.uk", "a.b", "a", "1b", "a.1b", "a.b.", "a..b", "a-b.c", "a.b-", "-a.b", "a_b", "a%20b",
        "a%2", "a%41", "1.2.3.4", "01.02.03.04", "1.2.3.4.", "1.2.3.4.x", "1.2.3.x", "1.2.3.", "1.2.3.4.5", "1.2.3.256",
        "999.1.1.1", "99999999999.1.1.1", "99999999999.example.com", "0x7f.1", "1.2.3.4:80", "1.2.3.4:80x", "1.2.3.4:80:90",
        "1.2.3.4:80/x", "h.com", "h.com:80", "h.com:", "h.com:0080", "h.com:65536", "h.com:2147483648", "h.com:4294967296",
        "h.com:-1", "h.com:80x", "h.com:00000000000000000000080", "u:p@h.com", "u@h.com", "@h.com", "@@h.com", "h.com@x",
        "h.com/a b", "h.com/a[b", "h.com#f g", "h.com?q=[", "h.com\\x", "h.com/\u00E9", "\u00E9.com", "\u4E2D\u6587.com",
        "h..", ".", "..a", "a..", "[::1]", "[::1]:80", "[fe80::1%25eth0]", "[::1", "[]", "[1:2:3:4:5:6:7:8:9]",
        "[1:2:3:4:5:6:7:8]", "[::ffff:1.2.3.4]", "[1:2:3:4:5:6:1.2.3.4]", "[::]", "[1::2::3]", "a.b.c.d.e", "a.b.c.d.",
        "\u212A.com", "M.COM", "WWW.H.COM", "m.m.x", "www.www.x", "x.m", "m.", "a\u0000b", "a\u0080b", "a\u00A0b", "a\uFFFFb",
        "a\uD83D\uDE00b", "a\uffffb", "h.com:000000000000000000000000000000000000080",
        "\u03A3.com", "\u0391\u03A3\u0391.com", "\u0391\u03A3", "\u03A3", "\u0391\u03A3\u4E2D", "\u0391\u03A3'1", "1\u03A31",
        "\u0391\u03A3' \u0391", "\u03A3\u03A3", "\u0391\u03A3\u03A3\u0391", "\u03A3 ", " \u03A3", "\u00C9.com", "\u0130.com",
        "\u00DF.com", "\u0131.com", "\u03A3-\u03A3.com", "www.\u03A3.com", "m.\u0391\u03A3\u0391", "\u0391\u03A3.\u03A3\u0391",
        "\u0391\u03A3\u2177", "\u2177\u03A3\u2177", "\u0391\u03A3.\u0391", "\u0391.\u03A3",
        "\u1E9E.com", "\uFB00.com", "\u0149.com", "\u01C6.com", "\u0587.com", "\u1F80.com", "\u0390.com", "\u03B0.com", "\u03C2.com",
        "\u03C3.com", "\u1FBC.com", "\u1FB6.com", "\u1F50.com", "\u1E96.com", "\u0345.com", "\u01F3.com", "\u01C4.com", "\uFB13.com",
        "\u2C65.com", "\uA64A.com", "\u1C89.com"
    )
    private val PREFIXES = listOf(
        "", "https://", "http://", "ftp://", "x://", "://", "https:", "https:/", "https:// ", " https://", "HTTPS://",
        "https:///", "h", "https://\u00A0"
    )
    private val SUFFIXES = listOf("", "/", "/path", "?q=1", "#f", "/a b", " ", "/\u00E9", "//x", ":80", "/a#b#c", "/a[b")
    private val LINKS = listOf(
        "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "http://youtu.be/dQw4w9WgXcQ", "https://youtube.com/shorts/abcdefghijk",
        "https://www.youtube.com/embed/abcdefghijk", "https://www.youtube.com/live/abcdefghijk",
        "https://m.youtube.com/watch?v=abcdefghijk&t=10s", "https://example.com/path#frag", "example.com", "www.example.com",
        "m.example.com", "m.www.example.com", "www.m.example.com", "wwwx", "m.x", " https://example.com ",
        "https://user:pass@example.com:8080/path?q=1#f", "https://youtu.be/abcdefghij", "https://youtu.be/abcdefghijkl",
        "https://www.youtube.com/watch?v=abcdefghijkl", "https://www.youtube.com/watch?V=abcdefghijk",
        "https://www.youtube.com/watch?v=abcdefghij-", "https://www.youtube.com/watch?v=abcdefghij_",
        "https://www.youtube.com/watch?v=abcdefghi.k", "https://x/v=abcdefghijk", "https://x/youtu.be/abcdefghijk",
        "https://x/shorts/abcdefghijk", "https://x/embed/abcdefghijk", "https://x/live/abcdefghijk",
        "https://x/v=abcdefghijkv=abcdefghijk", "https://example.com//", "https://example.com/#", "https://example.com#a/b",
        "example.com/", "example.com#a", "example.com#", "example.com##", "  ", "", "#", "/", "//", "https://", "http://",
        "HTTP://X", "hTtP://x", "https://a.b/c https://a.b/c", "http://x https://x http://x", "https://x\u2028y",
        "https://x\u3000y", "https://x\u200By", "https://[::1]", "https://1.2.3.4", "x://y", "https://a.b/c?d=e#f"
    )
    private val TEXTS = listOf(
        "text https://a.b/c and http://d.e/f end", "https://a.b/c\u00A0d", "https://a.b/c\u00E9d", "https://a.b/c\nd",
        "https://a.b/c\td", "https://a.b/c\u000Bd", "https://a.b/c\u000Cd", "https://a.b/c\rd", "https://a.b/c d", "https://a.b/c",
        "https://a.b/c,https://d.e/f", "https://a.b/c.https://d.e/f", "http://a.b/c https://a.b/c http://a.b/c",
        "https://a.b/c http://a.b/c https://a.b/c https://d.e", "xhttps://a.b", "https:/a.b", "https//a.b", "ttps://a.b",
        "https://a.b/c\u0000https://d.e", "https://a.b/c\u0001", "https://a.b/c\u001F", "https://a.b/c\u007F", "https://a.b/c\u0080",
        "https://a.b/c\u00A0", "https://a.b/c\u2028", "https://a.b/c\u2029", "https://a.b/c\u2000", "https://a.b/c\u3000",
        "https://a.b/c\uD83D\uDE00d", "https://a.b/c\uFFFF", "https://\u4E2D\u6587/\u00E9", "https://a.b/c?d=e&f=g#h",
        "https://a.b:8080/c", "http://user:pw@a.b/c", "HTTPS://A.B/C", "Http://a.b", "hTTps://a.b", "https://a.b/c/", "",
        " ", "no link here", "://a.b", "https://", "http://", "https:// https://", "ahttps://x.b/cbhttps://y.z/d"
    )
    private val SPEEDS = listOf(
        "2.35MiB/s", "512KiB/s", "1.2MB/s", "2.35 MiB/s", " 2.35MiB/s ", "at  2.35MiB/s", "2.35MIB/s", "2.35mib/s",
        "2.35MB", "2.35B", "2.35", "2.35 B", "x2.35MiB/s", "2.35MiB/s2.35MiB/s", "2.35M\u0130B/s", "2.35m\u0131B/s",
        "2.35\u212AB/s", "2.35\u212AiB/s", "2.35K\u0130B/s", "2.35k\u0131b/s", "2.35KiB/S", "2.35mib/S", "2.35biB/s",
        "2.35iB/s", "2.35\u0130B/s", "2.35\u0131B/s", "0.00B/s", "1.2.3MiB/s", ".5MiB/s", "5.MiB/s", "MiB/s", ".MiB/s",
        "1e3MiB/s", "+1MiB/s", "-1MiB/s", "1 MiB/s", "1\tMiB/s", "1\nMiB/s", "1\u000BMiB/s", "1\u000CMiB/s", "1\rMiB/s",
        "1\u00A0MiB/s", "1\u0000MiB/s", "1\u001CMiB/s", "1\u2003MiB/s", "1MiB/s", "1.5 KiB/s", "1.5\ts", "1.5_/s", "1.5\u00E9/s",
        "1.5/s", "1.5M/s", "1.5MiB/s/1.5MiB/s", "1.5MiB/s/1.5MiB/s/1.5MiB/s", "1.5MiB/s 1.5MiB/s", "1.5MB/s ETA 1.5MiB/s",
        "9".repeat(400) + "MiB/s", "0.1B/s", "0.05KiB/s", "0.049KiB/s", "0.95KiB/s", "1.05KiB/s", "1.15MiB/s", "1.25MiB/s",
        "2.25MiB/s", "2.35GiB/s", "3.5TiB/s", "1.5PiB/s", "1.5XiB/s", "1.5iB/s", "1.5BB/s", "1.5MiBB/s", "1.5MiiB/s",
        "1.5Mi\u212AB/s", "1.5MiB/s\u212A", "\u212A1.5MiB/s", "1.5\u212A\u212A/s", "1.5MiB/\u0073", "1.5MiB/\u017F", "1.5MiB/\u0131",
        "1.5MiB/\u212A", "1.5MiB/S", "1.5MiB/\u0053", "1.5MiB/\u0130", "1.5MiB/s/", "1.5MiB//s", "1.5MiB/ss", "1.5MiB/s1",
        "1.5MiB/s_", "1.5MiB/s\u00E9", "1.5MiB/s\u0000", "1.5MiB/s ", "1.5MiB/s\t", "1.5MiB/s\n"
    )
    private val YTDLP = listOf(
        "[download]  50.0% of 10.00MiB at  2.35MiB/s ETA 00:04", "at 512KiB/s", "at 1.2MB/s", "at  0.00B/s", "at 12.5 B/s",
        "at  2.35 MiB/s", "AT 2.35MiB/s", "at\t2.35MiB/s", "at  2.35MiB/s ETA", "at  .5MiB/s", "at  1.2.3MiB/s", "at  2.35MiB",
        "at 2.35MiB/s", "at  2.35MiB/ s", "at  2.35 MiB /s", "at 2.35MiB/s at 3MiB/s", "at 2.35MiB/s at 3MiB/s at 4MiB/s",
        "at  2.35\u00A0MiB/s", "at 2.35MiB/\u0073", "at 2.35MiB/\u017Fs", "at 2.35MiB/\u0131s", "at 2.35MiB/_s", "at 2.35MiB/ s",
        "at 2.35MiB/1s", "at 2.35MiB/ss", "at 2.35MiB/s1", "at 2.35MiB/s_", "at \u00E9MiB/s", "at  2.35MiB/s\u0000", "xat 2.35MiB/s",
        "at  2.35MiB/sx", "at  123456789012345678901234567890MiB/s", "at  MiB/s", "at  1MiB/s", "at1MiB/s",
        "at\t\n\u000B\u000C\r1MiB/s", "at  1MiB/s ", " at 1MiB/s", "at  1.5 KiB/s", "at  1.5\ts", "at  1.5_/s", "at  1.5\u00E9/s",
        "at  1.5/s", "at  1.5M/s", "at  1.5MiB/s/1.5MiB/s", "at  1.5MiB/s 1.5MiB/s", "at  1.5MiB/sx 1.5MiB/s", "at 1.5MiB/s/1.5MiB/s",
        "at 1.5MiB/s /1.5MiB/s", "at 1.5MiB/s/ 1.5MiB/s", "at 1.5MiB/s//1.5MiB/s", "at 1.5MiB/s/1.5MiB/s ", "at 1.5MiB/s /1.5MiB/s ",
        "at 1.5MiB/s\t/1.5MiB/s", "at 1.5MiB/s\n/1.5MiB/s", "at 1.5MiB/s\u000B/1.5MiB/s", "at 1.5MiB/s\u000C/1.5MiB/s",
        "at 1.5MiB/s\r/1.5MiB/s", "at 1.5MiB/s\u00A0/1.5MiB/s", "at 1.5MiB/s\u0000/1.5MiB/s", "at 1.5MiB/s\u2003/1.5MiB/s",
        "at 1.5MiB/s/\u00001.5MiB/s", "at 1.5MiB/s/\u001F1.5MiB/s", "at 1.5MiB/s/\u007F1.5MiB/s", "at 1.5MiB/s/\u00801.5MiB/s",
        "at 1.5MiB/s/\u20281.5MiB/s", "at 1.5MiB/s/\u30001.5MiB/s", "at 1.5MiB/s/\uD83D\uDE001.5MiB/s", "at 1.5MiB/s/\uFFFF1.5MiB/s",
        "at 1.5MiB/s/\u4E2D1.5MiB/s", "at 1.5MiB/s/1.5MiB/s/1.5MiB/s/1.5MiB/s", "at", "at ", "at  ", "at 1", "at 1.5", "at 1.5 ",
        "at 1.5M", "at 1.5Mi", "at 1.5MiB", "at 1.5MiB/", "at 1.5MiB/s", "a", "", " ", "1.5MiB/s", "at 1.5MiB/\u0130", "at 1.5MiB/\u212A",
        "at 1.5MiB/\u017F", "at 1.5MiB/\u0131", "at 1.5MiB/\u0130s", "at 1.5MiB/\u212As", "at 1.5MiB/\u017Fs", "at 1.5MiB/\u0131s",
        "at 1.5MiB/\u0130\u0130", "at 1.5MiB/\u212A\u212A", "at 1.5MiB/\u0130\u212A", "at 1.5MiB/\u0131\u0131"
    )
    private val FFMPEG = listOf(
        "frame=  100 fps= 25 q=28.0 size= 1024kB time=00:01:23.45 bitrate= 100.0kbits/s speed=1.5x", "time=00:00:00.00",
        "time=1:2:3", "time=01:02:03", "time= 1:2:3", "time=1:2", "time=::", "TIME=1:2:3", "xtime=1:2:3", "time=1:2:3 time=4:5:6",
        "time=99999999999:99:99", "time=9223372036854775807:0:0", "time=9223372036854775808:0:0", "time=4611686018427387904:1:1",
        "time=4611686018427387905:1:1", "time=0:0:0", "time=0000000000000000000000001:0002:0003", "time=\u0661:2:3", "time=1:2:3.999",
        "time=-1:2:3", "time=+1:2:3", "time=1:2:3:", "time=1:2:3:4", "time=", "time", "=", "1:2:3", "time=1:2:3x", "a time=1:2:3",
        "time=1:2:3\ntime=4:5:6", "time=2562047788:0:0", "time=2562047787:59:59", "time=153722867:16:7", "time=153722867:17:0",
        "time=153722867:16:8", "time=6148914691236517205:0:0", "time=6148914691236517206:0:0", "time=6148914691236517207:0:0",
        "time=18446744073709551616:0:0", "time=3074457345618258602:0:0", "time=3074457345618258603:0:0", "time=153722867280912930:0:0",
        "time=153722867280912931:0:0", "time=1:153722867280912930:0", "time=1:153722867280912931:0", "time=0:153722867280912930:0",
        "time=0:153722867280912931:0", "time=0:0:9223372036854775807", "time=0:0:9223372036854775806", "time=0:9223372036854775807:0",
        "time=1:0:0 time=1:0:0", "time=1:0:0 time=9223372036854775807:0:0", "time=9223372036854775807:0:0 time=1:0:0",
        "time=9223372036854775807:0:0 time=9223372036854775807:0:0", "time=\u0661\u0662:2:3", "time=1\u0662:2:3", "time=1:2:\u0663",
        "time=1:2:3\u0664", "time=\uFF11:2:3", "time=1:2:\uFF13"
    )
    private val ARIA = listOf(
        "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]", "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]",
        "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s", "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:]",
        "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s ]", "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4 s]",
        "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA: 4s]", "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB  ETA:4s]",
        "[#a1b2c3\t4.5MiB/10MiB(45%)\tCN:4\tDL:1.2MiB\tETA:4s]", "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s] [#b2 1B/2B(50%) CN:1 DL:1B ETA:1s]",
        "[# 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]", "[#a-b 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]",
        "[#a.b 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]x", "x[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]",
        "[#a 4.5MiB/10MiB(045%) CN:4 DL:1.2MiB]", "[#a 4.5MiB/10MiB(45%) CN:04 DL:1.2MiB]", "[#a .5MiB/10MiB(45%) CN:4 DL:1.2MiB]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:.2MiB]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s ETA:5s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u00A04s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u0000]",
        "[#\u00E9 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u00E9]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u00E9s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u0131]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u017F]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB/s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB] ", " [#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB\u000BETA:4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB\u000CETA:4s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB\rETA:4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB\nETA:4s]", "[#a 4.5MiB/10MiB(45%)CN:4 DL:1.2MiB]",
        "[#a 4.5MiB/10MiB(45%) CN:4DL:1.2MiB]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB] [#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s] [#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s] ETA:5s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]]]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]x[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s] [", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s][", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]\u00E9",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]\u0001", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]\u00A0", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]\t",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\t4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\n4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u000B4s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u000C4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\r4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u00004s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u001F4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u007F4s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u00804s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u20284s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u30004s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:\u20034s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u2028]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u3000]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u000B]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u000C]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\r]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\n]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u2029]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u2000]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s\u00A0x]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]x y", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s][#b 1B/2B(50%) CN:1 DL:1B ETA:1s]",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s] [#b 1B/2B(50%) CN:1 DL:1B]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s] [#b 1B/2B(50%) CN:1 DL:1B ETA:1s] ",
        "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s] ETA:5s] [#b 1B/2B(50%) CN:1 DL:1B ETA:1s]", "[#a 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]\u0000[#b 1B/2B(50%) CN:1 DL:1B ETA:1s]"
    )
    private val ETAS = listOf(
        "1h2m3s", "45s", "2m", "", "abc", "1h", "12", "1h2m3s4h", "99999999999999999999h", "1H2M", "1 h", "h1", "1s2s", "0s",
        " 1h", "1h ", "1h1", "hh", "1m1h", "-1h", "1h-2m", "9223372036854775807s", "9223372036854775808s", "4611686018427387904s",
        "4611686018427387905s", "153722867280912930s", "153722867280912931s", "2562047788015215h", "2562047788015216h",
        "1h9223372036854775807s", "1h9223372036854775806s", "2h9223372036854775807s", "18446744073709551616s",
        "6148914691236517206s", "6148914691236517207s", "6148914691236517208s", "1h1h1h1h1h1h1h1h1h1h1h1h1h1h1h1h1h1h1h1h1h",
        "9223372036854775807s9223372036854775807s", "153722867280912930m153722867280912930m", "1h2m3s1h2m3s1h2m3s", "1s1s1s1s",
        "0h0m0s", "00h00m00s", "1h0m0s", "0h1m0s", "0h0m1s", "\u0661h", "1\u0662m", "1h\u0662m3s", "s", "m", "h", "1", "1 ",
        " 1", "1s ", " 1s", "1s\t2m", "1s\n2m", "1s\u00A02m", "1s\u00002m", "1s\u00012m", "1s\u001F2m", "1s\u007F2m", "1s\u00802m",
        "1s\u20282m", "1s\u30002m", "1s\u20032m", "1s\uD83D\uDE002m", "1s\uFFFF2m", "1s\u4E2D2m", "1s\u00E92m", "1H", "1M", "1S", "1x",
        "x1h", "1hx", "1h1m1", "1m1", "1h1m", "1m1h", "3s2m1h", "3h2m1s", "1000000000000000000000s", "1s1s1s1s1s1s1s1s1s1s1s1s1s1s1s"
    )
    private val FLAGS = listOf(
        "--output", "-o", "--paths", "-P", "--exec", "--exec-before-download", "--load-info-json", "--cache-dir", "--no-cache-dir",
        "-a", "--batch-file", "--config-locations", "--config-location", "--cookies", "--cookies-from-browser", "--downloader",
        "--downloader-args", "--external-downloader", "--external-downloader-args", "--postprocessor-args", "--ppa",
        "--use-postprocessor", "--parse-metadata", "--print", "--dump-json", "--dump-single-json",
        "--format", "-f", "--audio-format", "--retries", "--x=y", "--output=foo", "-o=foo", "-ofoo", "--output=", "=x", "--=x", "-=x",
        "-x=", "--x", "value", "1", "-1", "--", "-", "a", "--a b", "\"--a b\"", "'--a'", "--a=\"b c\"", "\u00A0--x", "--x\u00A0",
        "--x=y=z", "-o x", "-o -x", "--x -y", "--x y z", "--x=y z", "-x y z w", "--x=y --z", "--cookies=x", "--cookies x", "-o=x",
        "-o=x y", "--output x y", "--output --x", "-a b c", "--print a b", "--exec=rm", "--exec rm", "--ppa x", "-P x", "--paths=x",
        "--no-cache-dir x", "--config-location x y", "--dump-json x", "--dump-single-json x", "--use-postprocessor x y",
        "--parse-metadata x", "--downloader-args x", "--external-downloader-args x y", "--load-info-json x", "--batch-file x",
        "--cookies-from-browser x", "--downloader x", "--external-downloader x", "--postprocessor-args x", "--exec-before-download x",
        "--config-locations x", "--cache-dir x", "--audio-format m4a", "-f best", "--retries 3", "--x --y z", "--x --y --z",
        "--x -y z", "-x -y z", "-x -y -z", "--x=y -y z", "--x=y -y=z", "-x=y z", "-x=y -z", "--x -y=z", "--x -y=z w", "--x -y z w",
        "--x=y -y z w", "\"--x\" \"y\"", "'--x' 'y'", "--x \"y z\"", "--x 'y z' w", "--x \"y z\" w", "--x \"y z\" \"w v\"",
        "--x \"y", "--x 'y", "--x y\"", "--x y'", "\"--x\"", "'--x'", "\"\"", "''", "\"\"\"\"", "'''", "--x \"\"", "--x ''",
        "--x \"\" y", "--x '' y", "--x \"\" \"\"", "--x '' ''", "--x \"\" ''", "--x=y\"z\"", "--x=\"y z\"w", "-x\"y z\"", "-x'y z'",
        "--x=\u00E9", "--x \u00E9", "\u00E9 --x", "--x=\u4E2D\u6587", "--x \u4E2D\u6587 \u00E9", "--x \uD83D\uDE00", "--x=\uD83D\uDE00",
        "--x \u0000", "--x\u0000", "\u0000--x", "--x \u001C", "--x\u001C", "--x \u007F", "--x\u007F", "--x \u0080", "--x\u0080",
        "--x \u00A0y", "--x\u00A0y", "--x \u2003y", "--x\u2003y", "--x \u2028y", "--x\u2028y", "--x \u3000y", "--x\u3000y",
        "--x\t", "\t--x", "--x\n", "\n--x", "--x\r", "\r--x", "--x\u000B", "\u000B--x", "--x\u000C", "\u000C--x", " --x ", "  --x  y  ",
        "--x  y", "--x   y   z", " --x y ", "--x y ", " --x y", "--x y z w v", "--x y z w v u", "--x=y z w", "--x=y z w v"
    )
    private val ID_BASES = listOf(
        "https://www.youtube.com/watch?v=", "https://youtu.be/", "https://youtube.com/shorts/", "https://www.youtube.com/embed/",
        "https://www.youtube.com/live/", "https://x/v=", "https://x/youtu.be/", "v=", "V=", "xV=", "shorts=", "xshorts/",
        "https://x/embed/", "https://x/live/", "https://x/shorts/", "https://x/youtu.be", "https://x/v", "https://x/v==", "v==",
        "https://x/live/v=", "https://x/embed/v=", "https://x/shorts/v=", "https://x/youtu.be/v="
    )
    private val ID_ENDS = listOf("", "&t=1", "/", "#f", " ", "?x", "%20", "x", "-", "_", ".", "\u00E9", "\u0000", "/v=abcdefghijk")
    private val NAME_PARTS = listOf(
        "a", "b c", "  ", "\t", "\n", "/", "\\", ":", "*", "?", "\"", "<", ">", "|", "%", "\u0000", "\u001F", "\u007F", "\u0080",
        "\u009F", "\u00A0", "\u2003", "\u3000", "\u2028", "\u000B", "\u000C", "\r", "\u001C", "\u00E9", "\u4E2D\u6587", "\uD83D\uDE00",
        "\uD83D", "\uDE00", "\u212A", "x", "y", "0", " ", "  ", "   "
    )
    // The codec names stay inside Unicode 13, the version of the JDK the tests run on: the JDK
    // leaves newer characters alone, Rust maps them.
    private val CODECS = listOf(
        "avc1.640028", "h264", "vp09.00.40.08", "vp9", "av01.0.05M.08", "hev1.1.6.L93.B0", "hvc1", "mp4a.40.2", "aac", "opus", "",
        "none", "unknown.codec", "avc1", "AVC1", "a", "a.b.c", "\u00DF.x", "\u0131.x", "\u017F", "\u0130", "x.", ".x", "..", "x",
        "avc", "vp", "av", "opu", "opus.1", "mp4a", "aa", "h26", "h265", "vp090", "vp09x", "av01x", "hev", "hvc", "avc1x", "h264x",
        "aacx", "opusx", "avc10", "vp9.", "av01.", "mp4a.", "aac.", "opus.", "x.avc1", "x.vp9", "\u00DF", "\u0131", "\u0130\u0131",
        "\uFB00", "\u0149", "\u1E9E", "\u212A", "\u00E9", "\u4E2D", "\uD83D\uDE00", "\u0000", "a\u0000", "avc1\u0000", "\u0000avc1",
        "A", "AB.C", "aB.c", "Avc1", "VP9", "AV01", "OPUS", "AAC", "H264", "Mp4a",
        "\u03A3.x", "\u03C2", "\u03C3", "\u0391\u03A3\u0391", "\u0390.x", "\u03B0.x", "\u1F80.x", "\u0587.x", "\u01C6.x", "\u01F3.x",
        "\u1E96.x", "\u1F50.x", "\u1FB6.x", "\u0345.x", "\u1FBC.x", "\uFB13.x", "\u2C65.x", "\uA64A.x", "\u1C89.x", "x.\u03A3", "\u03A3.\u03A3", "\u4E2D.x", "\uD83D\uDE00.x"
    )
    private val EXTS = listOf(
        "m4a", "webm", "ogg", "aac", "alac", "flac", "mp3", "vorbis", "wav", "", "M4A", "mp4", "m4a ", " m4a", "m4a\u0000",
        "AAC", "Opus", "opus", "OPUS", "m4A", "weBM", "best", "aac ", "alac.", "flacx", "mp3x", "vorbisx", "wavx", "m4aa"
    )
    private val ACODECS = listOf(
        "opus", "opus.1", "mp4a.40.2", "vorbis", "", "Opus", "none", "OPUS", "opusx", "opu", "opus ", " opus", "opus\u0000", "aac",
        "null", "mp4a", "opus.opus", "\u00E9opus", "opus\u00E9"
    )
    private val NOTES = listOf(
        "", "Premium", "premium", "PREMIUM", "Premium member", "1080p", "Prem\u0130um", "prem\u0131um", "Premium\u212A",
        "\u212Aremium", "xPremiumx", "PremiumPremium", "premiu", "pr\u0113mium", " Premium ", "premium premium", "PREM\u0130UM",
        "Premium\u00E9", "premium\u00E9", "PrEmIuM", "pREMIUM", "Premium\u0000", "\u0000Premium", "Premiumx", "xPremium",
        "premiumium", "prepremium", "Premiu", "Prem", "mium", "Premium Premium", "\u4E2DPremium\u4E2D", "Premium\uD83D\uDE00",
        "\uD83D\uDE00Premium", "Premium\uFFFF", "\uFFFFPremium", "Premium\u0080", "Premium\u0130\u0131", "Prem\u0131\u0130um"
    )
    private val MIMES = listOf(
        "video/mp4; codecs=\"avc1.640028, mp4a.40.2\"", "audio/mp4; codecs=\"mp4a.40.2\"", "video/webm; codecs=\"vp9, opus\"",
        "audio/webm; codecs=\"opus\"", "video/mp4", "audio/mp4", "video/mp4; codecs=\"\"", "video/mp4; codecs=\"avc1.640028,  mp4a.40.2 \"",
        "video/mp4;codecs=\"avc1\"", " video/mp4 ; codecs=\"avc1\"", "video/mp4; codecs=\"avc1, mp4a.40.2", "video/mp4; codecs=avc1",
        "video/mp4; codecs=\"avc1, , mp4a\"", "video/mp4; codecs=\" , avc1\"", "video/mp4; codecs=\"\u00A0avc1\u00A0, mp4a\"",
        "audio/mp4; codecs=\"\"", "audio/mp4; codecs=\" , \"", "text/plain", "", "video/", "audio/", "VIDEO/MP4",
        "video/mp4; codecs=\"avc1\"; foo=\"bar\"", "audio/mp4; codecs=\"mp4a.40.2\"; x", "video/mp4; codecs=\"avc1\"x",
        "video/mp4; codecs=\"avc1,mp4a\"", "video/mp4; codecs=\"avc1, mp4a, extra\"", "video/mp4; codecs=\",\"", "video/mp4; codecs=\",,\"",
        "video/mp4; codecs=\" \"", "video/mp4; codecs=\"  \"", "audio/mp4; codecs=\" \"", "audio/mp4; codecs=\"  \"",
        "video/mp4; codecs=\"avc1\u00A0\"", "video/mp4; codecs=\"\u00A0avc1\"", "video/mp4; codecs=\"\u2003avc1\u2003, \u3000mp4a\u3000\"",
        "video/mp4; codecs=\"\u2028avc1\u2028\"", "video/mp4; codecs=\"\u0000avc1\"", "video/mp4; codecs=\"avc1\u0000\"",
        "video/mp4; codecs=\"avc1, \u0000mp4a\"", "video/mp4; codecs=\"avc1\u0000, mp4a\"", "video/mp4; codecs=\"\u0000\"",
        "video/mp4; codecs=\"\u001Favc1\"", "video/mp4; codecs=\"\u007Favc1\"", "video/mp4; codecs=\"\u0080avc1\"",
        "video/mp4; codecs=\"\uFFFFavc1\"", "video/mp4; codecs=\"\uD83D\uDE00avc1\"", "video/mp4; codecs=\"avc1\uD83D\uDE00\"",
        "video/mp4; codecs=\"\u4E2D\u6587, \u00E9\"", "video/mp4; codecs=\"avc1, \u4E2D\u6587\"", "video/mp4; codecs=\"avc1; mp4a\"",
        "video/mp4; codecs=\"avc1\\\"mp4a\"", "video/mp4; codecs=\"avc1' mp4a\"", "video/mp4; codecs='avc1'", "video/mp4; codecs=\"\"\"",
        "video/mp4; codecs=\"\"x\"", "video/mp4; codecs=\"a\"\"b\"", "video/mp4; codecs=\"a\"\"\"", "video/mp4; codecs=\"\"\"\"",
        "video/mp4;codecs=\"avc1, mp4a\";", "video/mp4 ;codecs=\"avc1\"", "video/mp4; codecs =\"avc1\"", "video/mp4; codecs= \"avc1\"",
        "video/mp4; codecs=\"avc1\" ;", "video/mp4;; codecs=\"avc1\"", "video/mp4; codecs=\"avc1\"; codecs=\"vp9\"",
        "video/mp4; codecs=\"avc1\"; x=\"y, z\"", "video/mp4; x=\"y\"; codecs=\"avc1\"", "video/mp4; x=\"codecs=\\\"vp9\\\"\"",
        "video/mp4; codecs=\"avc1\"", "video/mp4; codecs=\"avc1, mp4a.40.2\"", "video/mp4; codecs=\"avc1, mp4a.40.2, vp9\"",
        "audio/mp4; codecs=\"mp4a.40.2, avc1\"", "audio/mp4; codecs=\"opus, opus\"", "audio/mp4; codecs=\"mp4a, \"",
        "audio/mp4; codecs=\", mp4a\"", "audio/mp4; codecs=\" , , \"", "audio/mp4; codecs=\"mp4a.40.2\"", "audio/mp4; codecs=\"mp4a.40.2, x\"",
        "audio/webm; codecs=\"opus, vp9\"", "audio/webm; codecs=\"opus, opus\"", "audio/mp4 ; codecs=\"mp4a\"", " audio/mp4; codecs=\"mp4a\"",
        "audio/mp4 ;codecs=\"mp4a\"", "audio/mp4; codecs=\"mp4a\" ", "audio/mp4 ; ", "audio/mp4 ;", "audio/mp4;", "audio/mp4;x",
        "audio/mp4\u00A0", "\u00A0audio/mp4", "audio/mp4\u2003", "\u2003audio/mp4", "audio/mp4\u2028", "audio/mp4\u3000",
        "audio/mp4\u0000", "\u0000audio/mp4", "audio/mp4\u0001", "audio/mp4\u007F", "audio/mp4\u0080", "audio/mp4\uFFFF",
        "audio/mp4\uD83D\uDE00", "audio/mp4\u00E9", "audio/mp4x", "audio/mp4/", "audio/mp4//", "audio/mp4/a", "audio/mp4/a/b",
        "audio//mp4", "audio/", "audio", "audio/x", "audio/x; codecs=\"x\"", "video/mp4; codecs=\"avc1\"", "video/mp4; codecs=\"avc1, mp4a\"",
        "video/mp4; codecs=\"\"", "video/mp4; codecs=\" \"", "video/mp4; codecs=\",\"", "video/mp4; codecs=\",,\"",
        "video/mp4; codecs=\"avc1, \"", "video/mp4; codecs=\" , mp4a\"", "video/mp4; codecs=\"avc1, mp4a, \"",
        "video/mp4; codecs=\"\u00A0\"", "video/mp4; codecs=\"\u00A0, \u00A0\"", "video/mp4; codecs=\"avc1,\u00A0mp4a\"",
        "video/mp4; codecs=\"\u00A0avc1, mp4a\"", "video/mp4; codecs=\"avc1, \u00A0mp4a\"", "video/mp4; codecs=\"\u00A0avc1, \u00A0mp4a\"",
        "video/mp4; codecs=\"\u00A0avc1,\u00A0mp4a\u00A0\"", "video/mp4; codecs=\"\u2003\"", "video/mp4; codecs=\"\u3000\"",
        "video/mp4; codecs=\"\u2028\"", "video/mp4; codecs=\"\u0000\"", "video/mp4; codecs=\"\u001F\"", "video/mp4; codecs=\"\u007F\"",
        "video/mp4; codecs=\"\u0080\"", "video/mp4; codecs=\"\uFFFF\"", "video/mp4; codecs=\"\uD83D\uDE00\"", "video/mp4; codecs=\"\u4E2D\u6587\"",
        "video/mp4; codecs=\"avc1\"; codecs=\"vp9\"", "video/mp4; x=\"y\"; codecs=\"avc1\"", "video/mp4; codecs=\"avc1\"; x=\"y, z\"",
        "video/mp4; codecs=\"avc1\\\"mp4a\"", "video/mp4; codecs=\"avc1' mp4a\"", "video/mp4; codecs='avc1'", "video/mp4; codecs=\"\"\"",
        "video/mp4; codecs=\"\"x\"", "video/mp4; codecs=\"a\"\"b\"", "video/mp4; codecs=\"a\"\"\"", "video/mp4; codecs=\"\"\"\"",
        "video/mp4;codecs=\"avc1, mp4a\";", "video/mp4 ;codecs=\"avc1\"", "video/mp4; codecs =\"avc1\"", "video/mp4; codecs= \"avc1\"",
        "video/mp4; codecs=\"avc1\" ;", "video/mp4;; codecs=\"avc1\"", "video/mp4; codecs=\"avc1\"x", "video/mp4; codecs=\"avc1",
        "video/mp4; codecs=avc1", "video/mp4; codecs=\"avc1, mp4a.40.2", "video/mp4; codecs=\"avc1,  mp4a.40.2 \"",
        "video/mp4; codecs=\"avc1, , mp4a\"", "video/mp4; codecs=\" , avc1\"", "video/mp4; codecs=\"\u00A0avc1\u00A0, mp4a\"",
        "video/mp4; codecs=\"avc1,\u00A0\u00A0mp4a\"", "video/mp4; codecs=\"\u00A0\u00A0avc1, \u00A0\u00A0mp4a\"",
        "video/mp4; codecs=\"avc1, mp4a, extra\"", "video/mp4; codecs=\"avc1,mp4a\"", "video/mp4; codecs=\",\"", "video/mp4; codecs=\",,\"",
        "video/mp4; codecs=\"avc1, mp4a.40.2\" ", "video/mp4; codecs=\"avc1, mp4a.40.2\"\u00A0", "video/mp4; codecs=\"avc1, mp4a.40.2\"\u0000",
        " video/mp4 ; codecs=\"avc1\"", "video/mp4 ; codecs=\"avc1\"", "video/mp4; codecs=\"avc1\"", "video/mp4; codecs=\"avc1\";",
        "video/mp4", "video/mp4 ", " video/mp4", "video/mp4\u00A0", "video/mp4\u2003", "video/mp4\u2028", "video/mp4\u3000",
        "video/mp4\u0000", "video/mp4\u0001", "video/mp4\u001F", "video/mp4\u007F", "video/mp4\u0080", "video/mp4\uFFFF",
        "video/mp4\uD83D\uDE00", "video/mp4\u00E9", "video/mp4\u4E2D", "video/mp4x", "video/mp4/", "video/mp4//", "video/mp4/a",
        "video/mp4/a/b", "video//mp4", "video/", "video", "video/x", "video/x; codecs=\"x\"", "VIDEO/MP4", "Video/Mp4",
        "text/plain", "application/json", "", " ", ";", "; codecs=\"avc1\"", "x; codecs=\"avc1\"", "xvideo/mp4", "x audio/mp4",
        "audio/mp4; codecs=\"mp4a\"", "audio/mp4; codecs=\"mp4a.40.2\"", "audio/mp4; codecs=\"mp4a.40.2, avc1\"",
        "audio/mp4; codecs=\"opus, opus\"", "audio/mp4; codecs=\"mp4a, \"", "audio/mp4; codecs=\", mp4a\"", "audio/mp4; codecs=\" , , \"",
        "audio/mp4; codecs=\"\"", "audio/mp4; codecs=\" \"", "audio/mp4; codecs=\",\"", "audio/mp4; codecs=\",,\"",
        "audio/mp4; codecs=\"\u00A0\"", "audio/mp4; codecs=\"\u00A0, \u00A0\"", "audio/mp4; codecs=\"mp4a,\u00A0opus\"",
        "audio/mp4; codecs=\"\u00A0mp4a, opus\"", "audio/mp4; codecs=\"mp4a, \u00A0opus\"", "audio/mp4; codecs=\"\u00A0mp4a, \u00A0opus\"",
        "audio/mp4; codecs=\"\u00A0mp4a,\u00A0opus\u00A0\"", "audio/mp4; codecs=\"\u2003\"", "audio/mp4; codecs=\"\u3000\"",
        "audio/mp4; codecs=\"\u2028\"", "audio/mp4; codecs=\"\u0000\"", "audio/mp4; codecs=\"\u001F\"", "audio/mp4; codecs=\"\u007F\"",
        "audio/mp4; codecs=\"\u0080\"", "audio/mp4; codecs=\"\uFFFF\"", "audio/mp4; codecs=\"\uD83D\uDE00\"", "audio/mp4; codecs=\"\u4E2D\u6587\"",
        "audio/mp4; codecs=\"mp4a\"; codecs=\"opus\"", "audio/mp4; x=\"y\"; codecs=\"mp4a\"", "audio/mp4; codecs=\"mp4a\"; x=\"y, z\"",
        "audio/mp4; codecs=\"mp4a\\\"opus\"", "audio/mp4; codecs=\"mp4a' opus\"", "audio/mp4; codecs='mp4a'", "audio/mp4; codecs=\"\"\"",
        "audio/mp4; codecs=\"\"x\"", "audio/mp4; codecs=\"a\"\"b\"", "audio/mp4; codecs=\"a\"\"\"", "audio/mp4; codecs=\"\"\"\"",
        "audio/mp4;codecs=\"mp4a, opus\";", "audio/mp4 ;codecs=\"mp4a\"", "audio/mp4; codecs =\"mp4a\"", "audio/mp4; codecs= \"mp4a\"",
        "audio/mp4; codecs=\"mp4a\" ;", "audio/mp4;; codecs=\"mp4a\"", "audio/mp4; codecs=\"mp4a\"x", "audio/mp4; codecs=\"mp4a",
        "audio/mp4; codecs=mp4a", "audio/mp4; codecs=\"mp4a.40.2", "audio/mp4; codecs=\"mp4a,  opus \"",
        "audio/mp4; codecs=\"mp4a, , opus\"", "audio/mp4; codecs=\" , mp4a\"", "audio/mp4; codecs=\"\u00A0mp4a\u00A0, opus\"",
        "audio/mp4; codecs=\"mp4a,\u00A0\u00A0opus\"", "audio/mp4; codecs=\"\u00A0\u00A0mp4a, \u00A0\u00A0opus\"",
        "audio/mp4; codecs=\"mp4a, opus, extra\"", "audio/mp4; codecs=\"mp4a,opus\"", "audio/mp4; codecs=\"mp4a, mp4a, opus\"",
        "audio/mp4; codecs=\"mp4a.40.2\" ", "audio/mp4; codecs=\"mp4a.40.2\"\u00A0", "audio/mp4; codecs=\"mp4a.40.2\"\u0000",
        " audio/mp4 ; codecs=\"mp4a\"", "audio/mp4 ; codecs=\"mp4a\"", "audio/mp4; codecs=\"mp4a\";", "audio/mp4", "audio/mp4 ",
        " audio/mp4", "audio/mp4\u00A0", "audio/mp4\u2003", "audio/mp4\u2028", "audio/mp4\u3000", "audio/mp4\u0000", "audio/mp4\u0001",
        "audio/mp4\u001F", "audio/mp4\u007F", "audio/mp4\u0080", "audio/mp4\uFFFF", "audio/mp4\uD83D\uDE00", "audio/mp4\u00E9",
        "audio/mp4\u4E2D", "audio/mp4x", "audio/mp4/", "audio/mp4//", "audio/mp4/a", "audio/mp4/a/b", "audio//mp4", "audio/", "audio",
        "audio/x", "audio/x; codecs=\"x\"", "AUDIO/MP4", "Audio/Mp4", "audio/webm; codecs=\"opus\"", "audio/webm; codecs=\"opus, vp9\"",
        "audio/webm; codecs=\"opus, opus\"", "video/webm; codecs=\"vp9, opus\"", "video/webm; codecs=\"vp9\"", "video/webm"
    )
    private val LENGTHS = listOf(
        "", "0", "12345", " 123", "123 ", "abc", "-5", "+5", "9223372036854775807", "9223372036854775808", "-9223372036854775808",
        "-9223372036854775809", "1e3", "12.5", "\u0661\u0662\u0663", "0x10", "\u0000123", "1 2", "--5", "+", "-", "00012", "1\u0663",
        "\uFF11\uFF12", "12\u0000", "12345678901234567890", "\u0000", "  ", "1_2", "++1", "+-1", "1\u00B2", "\u2460", "\u000A7", "/123",
        "!1", "\u00001", "1\u0001", "\u00011", "- 1", "+ 1", "-\u0661", "+\u0661", "\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668\u0669\u0660",
        "1234567890123456789012345678901234567890", "0000000000000000000000000000000000000000000000000000000000000000000000000000000000000001"
    )
    private val ITAGS = listOf("18", "140", "251", "", "0", "-1", "abc", " 18", "18 ", "\u0661\u0668", "18\u0000", "\u000018", "\u00E9")
    private val SIZES = listOf(
        0, -1, 1, 50, 100, 100, 200, 123456789, 1L shl 40, Long.MAX_VALUE, Long.MIN_VALUE, 2, 3, 99, 101, 1L shl 30
    )
    private val RES = listOf(
        144, 240, 360, 480, 720, 1080, 1440, 2160, 122, 123, 124, 204, 205, 206, 275, 276, 277, 306, 307, 308, 408, 409, 410, 612, 613,
        614, 917, 918, 919, 1223, 1224, 1225, 1835, 1836, 1837, 2483, 2484, 2485, 0, -1, 1, 143, 145, 239, 241, 359, 361, 479, 481, 719,
        721, 1079, 1081, 1439, 1441, 2159, 2161, 3000, Int.MAX_VALUE, Int.MIN_VALUE, 720, 720, 1080, 1080
    )
    private val FPS = listOf(0, 24, 25, 30, 30, 50, 60, 60, 120, -1, Int.MAX_VALUE, Int.MIN_VALUE, 1, 59, 61)
    private val VCODECS = listOf("avc1.640028", "avc1", "vp09.00.40.08", "vp09", "vp9", "av01", "", "none", "avc", "AVC1", "vp090", "avc1.4d401f")
    private val TBRS = listOf(0, 1, 64, 128, 128, 160, 160, 320, 500, 1000, -1, Int.MAX_VALUE, Int.MIN_VALUE, 2, 2)
    private val PROTOS = listOf(
        "https", "m3u8", "m3u8_native", "http", "", "M3U8", "https ", "m3u8 ", "x-m3u8", "https://x/y.m3u8?z", "m3u8x", "http://x"
    )

    // ---- The cases -----------------------------------------------------------------------------

    private fun build(): List<EngineCase> {
        val r = Random(SEED)
        val out = ArrayList<EngineCase>(16000)

        fun add(fn: String, vararg args: Any?) = out.add(EngineCase(fn, args.toList()))
        fun <T> List<T>.pick(): T = this[r.nextInt(size)]
        fun word(min: Int, max: Int, alphabet: String): String =
            (0 until r.nextInt(min, max + 1)).map { alphabet[r.nextInt(alphabet.length)] }.joinToString("")
        fun mutate(s: String): String {
            var t = s
            repeat(r.nextInt(1, 4)) {
                if (t.isEmpty()) return@repeat
                val i = r.nextInt(t.length)
                val c = ODD[r.nextInt(ODD.length)]
                t = when (r.nextInt(3)) {
                    0 -> t.removeRange(i, i + 1)
                    1 -> t.substring(0, i) + c + t.substring(i)
                    else -> t.substring(0, i) + c + t.substring(i + 1)
                }
            }
            return t
        }
        fun text(pool: List<String>): String = if (r.nextInt(4) == 0) mutate(pool.pick()) else pool.pick()
        fun intAny(): Int = if (r.nextInt(3) == 0) INTS.pick() else r.nextInt()
        fun longAny(): Long = if (r.nextInt(3) == 0) LONGS.pick() else r.nextLong()
        fun ints(max: Int, pool: List<Int>): List<Int> = List(r.nextInt(max + 1)) { pool.pick() }
        fun longs(max: Int, pool: List<Long>): List<Long> = List(r.nextInt(max + 1)) { pool.pick() }
        fun texts(max: Int, pool: List<String>): List<String> = List(r.nextInt(max + 1)) { pool.pick() }
        fun many(fn: String, random: () -> List<Any?>) = repeat(RANDOM) { out.add(EngineCase(fn, random())) }

        // Text and numbers.
        for (v in INTS) add("fmt", v)
        many("fmt") { listOf(intAny()) }
        for (v in LONGS) { add("fmtSize", v); add("fmtSpeed", v) }
        many("fmtSize") { listOf(longAny()) }
        many("fmtSpeed") { listOf(longAny()) }
        for (s in SPEEDS) add("parseSpeed", s)
        many("parseSpeed") {
            val n = word(0, 8, "0123456789.")
            val ws = if (r.nextInt(3) == 0) "" else SPACES.pick().repeat(r.nextInt(1, 3))
            val unit = listOf("", "K", "M", "G", "T", "k", "m", "g", "t", "\u212A", "B", "i", "x").pick()
            val i = listOf("", "i", "I", "\u0130", "\u0131", "j").pick()
            val b = listOf("B", "b", "V", "").pick()
            val pre = if (r.nextInt(3) == 0) word(0, 4, "at x") else ""
            val post = if (r.nextInt(3) == 0) word(0, 4, "/s ETAx") else ""
            listOf(if (r.nextInt(2) == 0) text(SPEEDS) else pre + n + ws + unit + i + b + post)
        }
        for (s in TEXTS) { add("extractUrl", s); add("allUrls", s) }
        many("extractUrl") { listOf(text(TEXTS)) }
        many("allUrls") {
            val parts = List(r.nextInt(1, 5)) { LINKS.pick() }
            listOf(if (r.nextInt(3) == 0) mutate(parts.joinToString(listOf(" ", "\n", ", ", "\t", "\u00A0", "", "|", " x ").pick())) else parts.joinToString(listOf(" ", "\n", ", ", "\t", "\u00A0", "", "|", " x ").pick()))
        }
        for (link in LINKS) { add("siteOf", link); add("videoKey", link); add("metaVideoId", link) }
        for (host in HOSTS) add("siteOf", "https://$host")
        for (host in HOSTS) add("siteOf", host)
        many("siteOf") {
            val s = PREFIXES.pick() + HOSTS.pick() + SUFFIXES.pick()
            listOf(if (r.nextInt(4) == 0) mutate(s) else s)
        }
        for (f in FLAGS) {
            add("splitArgs", f)
            add("extraArgsProblem", f)
            add("extraOptions", f)
        }
        repeat(7) { add("splitArgs", "  --a b  c  ") }
        many("splitArgs") {
            val parts = List(r.nextInt(0, 9)) { FLAGS.pick() }
            listOf(if (r.nextInt(3) == 0) mutate(parts.joinToString(" ")) else parts.joinToString(if (r.nextInt(4) == 0) SPACES.pick() else " "))
        }
        many("extraArgsProblem") {
            val parts = List(r.nextInt(0, 7)) { if (r.nextInt(3) == 0) FLAGS.pick() else listOf("--x", "-y", "--z=1", "-f", "v", "1", "a b", "\"q q\"", "-", "--", "-o", "--print", "--x=y").pick() }
            listOf(if (r.nextInt(4) == 0) mutate(parts.joinToString(" ")) else parts.joinToString(" "))
        }
        many("extraOptions") {
            val parts = List(r.nextInt(0, 7)) { if (r.nextInt(3) == 0) FLAGS.pick() else listOf("--x", "-y", "--z=1", "-f", "v", "1", "a b", "\"q q\"", "-", "--", "-o", "--print", "--x=y").pick() }
            listOf(if (r.nextInt(4) == 0) mutate(parts.joinToString(" ")) else parts.joinToString(" "))
        }
        many("videoKey") {
            val id = when (r.nextInt(6)) {
                0 -> word(11, 11, "abcXYZ019_-")
                1 -> word(8, 14, "abcXYZ019_-.")
                2 -> word(0, 3, "abc")
                else -> "dQw4w9WgXcQ"
            }
            val s = ID_BASES.pick() + id + ID_ENDS.pick()
            listOf(if (r.nextInt(4) == 0) mutate(s) else s)
        }
        many("metaVideoId") {
            val id = when (r.nextInt(6)) {
                0 -> word(11, 11, "abcXYZ019_-")
                1 -> word(8, 14, "abcXYZ019_-.")
                2 -> word(0, 3, "abc")
                else -> "dQw4w9WgXcQ"
            }
            val s = ID_BASES.pick() + id + ID_ENDS.pick()
            listOf(if (r.nextInt(4) == 0) mutate(s) else s)
        }
        for (n in 115..124) {
            for (pad in listOf("", " ", "  ", "\t", "\u00A0")) {
                add("cleanFileName", "x".repeat(n) + pad)
                add("cleanFileName", "x".repeat(n) + "\uD83D\uDE00" + pad)
                add("cleanFileName", "x".repeat(n) + "\uD83D\uDE00y" + pad)
                add("cleanFileName", "x".repeat(n - 1) + "\uD83D\uDE00" + pad)
            }
        }
        for (p in NAME_PARTS) add("cleanFileName", p)
        many("cleanFileName") {
            val s = when (r.nextInt(4)) {
                0 -> mutate(NAME_PARTS.pick())
                1 -> "x".repeat(r.nextInt(110, 126)) + NAME_PARTS.pick() + NAME_PARTS.pick()
                2 -> NAME_PARTS.pick() + "x".repeat(r.nextInt(110, 126)) + NAME_PARTS.pick()
                else -> List(r.nextInt(0, 12)) { NAME_PARTS.pick() }.joinToString("")
            }
            listOf(s)
        }
        for (s in listOf("", "\"", "a\"b", "\"\"", "a", "\u00E9\"", "\uD83D\uDE00\"", "\"\"\"", "\u0000\"")) add("csvCell", s)
        many("csvCell") { listOf(if (r.nextInt(2) == 0) mutate("a\"b") else word(0, 12, ODD)) }

        // Progress lines.
        for (s in FFMPEG) add("ffmpegTime", s)
        many("ffmpegTime") {
            val s = "time=" + word(1, 12, "0123456789") + ":" + word(1, 12, "0123456789") + ":" + word(1, 12, "0123456789")
            listOf(if (r.nextInt(2) == 0) text(FFMPEG) else word(0, 3, ODD) + s + word(0, 3, ODD))
        }
        for (s in YTDLP) add("ytDlpSpeed", s)
        many("ytDlpSpeed") {
            val ws = SPACES.pick().repeat(r.nextInt(1, 3))
            val s = "at" + ws + word(1, 6, "0123456789.") + SPACES.pick() + word(1, 4, "KMGkmgtiB/s") + word(0, 3, ODD)
            listOf(if (r.nextInt(2) == 0) text(YTDLP) else s)
        }
        for (s in ARIA) add("aria2cLine", s)
        many("aria2cLine") {
            val ws = SPACES.pick()
            val s = "[#" + word(0, 6, "abz09_-.") + ws + word(1, 4, "0123456789.") + word(0, 3, "KMGkiB") + "/" +
                word(1, 4, "0123456789.") + word(0, 3, "KMGkiB") + "(" + word(1, 3, "0123456789") + "%)" + ws +
                "CN:" + word(1, 3, "0123456789") + ws + "DL:" + word(1, 4, "0123456789.") + word(0, 3, "KMGkiB") +
                (if (r.nextInt(2) == 0) ws + "ETA:" + word(0, 4, ODD) else "") + "]"
            listOf(if (r.nextInt(3) == 0) text(ARIA) else s)
        }
        add("etaSecs", null)
        for (s in ETAS) add("etaSecs", s)
        many("etaSecs") {
            val s = if (r.nextInt(5) == 0) null else List(r.nextInt(0, 6)) { word(1, 20, "0123456789") + listOf("h", "m", "s", "H", "M", "S", "x", " ").pick() }
                .joinToString(listOf("", " ", "x", ":").pick())
            listOf(s)
        }

        // Extra yt-dlp options.
        add("blockedFlags")
        for (k in -2..8) add("nameTemplate", k)
        many("nameTemplate") { listOf(if (r.nextInt(2) == 0) r.nextInt(-2, 9) else intAny()) }

        // The quality list.
        for (ext in listOf("mp4", "mhtml", "MHTML", "")) for (v in listOf("avc1", "none", "images", "")) for (a in listOf("mp4a", "none", "")) {
            add("qStream", ext, v, a, 0L, "")
            add("qStream", ext, v, a, -1L, "Premium")
        }
        many("qStream") {
            listOf(
                listOf("mp4", "webm", "mhtml", "MHTML", "", "m4a", "mp4 ").pick(),
                listOf("avc1.640028", "vp09.00.40.08", "av01.0.05M.08", "none", "null", "images", "", "NONE", "None", "nullx", "imagesx").pick(),
                listOf("mp4a.40.2", "opus", "none", "null", "", "NULL", "null ").pick(),
                SIZES.pick(),
                text(NOTES)
            )
        }
        for (h in RES) add("qHeights", listOf(h))
        many("qHeights") { listOf(ints(8, RES)) }
        for (h in listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 1081, 100, 0, -1, Int.MAX_VALUE)) {
            add("qPick", listOf(h, h), listOf(30, 60), listOf("avc1", "vp09"), listOf(100L, 50L), h)
            add("qPick", listOf(h, h), listOf(30, 30), listOf("avc1", "vp09"), listOf(0L, 0L), h)
            add("qPick", listOf(h, h, h), listOf(60, 60, 30), listOf("vp09", "avc1", "avc1"), listOf(100L, 100L, 50L), h)
            add("qPick", listOf(h), listOf(30), listOf("avc1"), listOf(-1L), h)
            add("qPick", emptyList<Int>(), emptyList<Int>(), emptyList<String>(), emptyList<Long>(), h)
            add("qPick", listOf(h), listOf(30), listOf("avc1"), listOf(1L), 2160)
        }
        many("qPick") {
            listOf(
                List(r.nextInt(0, 7)) { RES.pick() }, List(r.nextInt(0, 7)) { FPS.pick() },
                List(r.nextInt(0, 7)) { VCODECS.pick() }, List(r.nextInt(0, 7)) { SIZES.pick() },
                if (r.nextInt(2) == 0) listOf(144, 240, 360, 480, 720, 1080, 1440, 2160).pick() else INTS.pick()
            )
        }
        add("qAudioSize", emptyList<String>(), emptyList<Int>(), emptyList<Long>(), emptyList<String>())
        add("qAudioSize", listOf("m4a"), listOf(128), listOf(10L), listOf("https"))
        add("qAudioSize", listOf("m4a"), listOf(128), listOf(0L), listOf("https"))
        add("qAudioSize", listOf("webm"), listOf(160), listOf(10L), listOf("https"))
        add("qAudioSize", listOf("webm", "m4a"), listOf(160, 128), listOf(20L, 10L), listOf("https", "https"))
        add("qAudioSize", listOf("m4a", "webm"), listOf(128, 160), listOf(10L, 20L), listOf("https", "https"))
        // the highest bitrate is not sized; two of the same bitrate, one of them not sized
        add("qAudioSize", listOf("m4a", "m4a"), listOf(128, 256), listOf(10L, 0L), listOf("https", "https"))
        add("qAudioSize", listOf("m4a", "m4a"), listOf(256, 256), listOf(0L, 25L), listOf("https", "m3u8"))
        add("qAudioSize", listOf("m4a", "m4a"), listOf(256, 256), listOf(20L, 25L), listOf("https", "https"))
        add("qAudioSize", listOf("m4a", "m4a", "webm"), listOf(128), listOf(5L, 7L, 9L), listOf("https"))
        many("qAudioSize") { listOf(texts(5, EXTS), ints(5, TBRS), longs(5, SIZES), texts(5, PROTOS)) }
        many("qOrderVideos") { listOf(ints(6, RES), ints(6, FPS), ints(6, TBRS)) }
        many("qOrderAudios") { listOf(ints(6, TBRS), longs(6, SIZES)) }
        for (c in CODECS) add("qCodecName", c)
        many("qCodecName") { listOf(text(CODECS)) }
        for (k in INTS) add("qBitrate", k)
        many("qBitrate") { listOf(intAny()) }
        for (res in listOf(0, 1, 1080, 2160, -1, Int.MAX_VALUE, Int.MIN_VALUE)) for (fps in FPS) add("qResolution", res, fps)
        many("qResolution") { listOf(intAny(), FPS.pick()) }
        for (ext in EXTS) for (acodec in ACODECS) add("qAudioFormat", ext, acodec)
        many("qAudioFormat") { listOf(text(EXTS), text(ACODECS)) }

        // YouTube's player API.
        for (m in MIMES) { add("metaConvert", m, "18", 640, 360, 30, "12345"); add("metaRich", listOf(m), listOf(640), listOf(360)) }
        many("metaConvert") {
            listOf(text(MIMES), ITAGS.pick(), intAny(), intAny(), intAny(), text(LENGTHS))
        }
        many("metaRich") {
            val mimes = texts(6, MIMES)
            val n = mimes.size
            val dims = listOf(0, -1, 1, 16, 320, 640, 1280, 1920, 2560, 3840, 1080, 720, 480, 360, 144, 2160, 4320, Int.MAX_VALUE, Int.MIN_VALUE)
            val widths = List(if (r.nextInt(4) == 0) r.nextInt(0, 7) else n) { dims.pick() }
            val heights = List(if (r.nextInt(4) == 0) r.nextInt(0, 7) else n) { dims.pick() }
            listOf(mimes, widths, heights)
        }
        return out
    }
}
