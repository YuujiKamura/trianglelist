package com.jpaver.trianglelist.datamanager

/**
 * CSV の 1 欄に書く文字。読む側 (公開済みのアプリと Web を含む) は囲みを知らず、
 * 改行とカンマで切るだけなので、区切りになる文字は見た目の近い字に替えて書く。
 * Web 側の web-js/src/csv-field.ts と同じ規則。
 */
internal fun csvField(value: String): String =
    value.replace(",", "，").replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ')
