package com.edgarguitarist.reproductor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VisitasTest {
    @Test fun carpetaDelArchivo() {
        assertEquals("smb://pc/PLEX/Serie/T%201", carpetaDeRed("smb://pc/PLEX/Serie/T%201/Cap%201.mkv"))
        assertEquals("smb://pc/PLEX", carpetaDeRed("smb://pc/PLEX/peli.mkv"))
        assertNull(carpetaDeRed("smb://pc/PLEX"))
        assertNull(carpetaDeRed("file:///sdcard/Download/a.mp4"))
    }
}
