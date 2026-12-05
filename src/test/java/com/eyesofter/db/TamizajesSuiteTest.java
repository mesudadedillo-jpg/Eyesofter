package com.eyesofter.db;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Reglas de la fase 4 (tamizajes directo en el portal) que no necesitan base de datos. */
class TamizajesSuiteTest {

    @Test
    void semaforoSeEscribeComoElEnumDelPortal() {
        assertEquals("Verde", TamizajesSuite.semaforoPortal("VERDE"));
        assertEquals("Amarillo", TamizajesSuite.semaforoPortal("amarillo"));
        assertEquals("Rojo", TamizajesSuite.semaforoPortal(" ROJO "));
        assertNull(TamizajesSuite.semaforoPortal("AZUL"));
        assertNull(TamizajesSuite.semaforoPortal(null));
    }

    @Test
    void rojoEsMasGraveQueAmarilloYVerde() {
        assertTrue(TamizajesSuite.gravedad("Rojo") > TamizajesSuite.gravedad("Amarillo"));
        assertTrue(TamizajesSuite.gravedad("Amarillo") > TamizajesSuite.gravedad("Verde"));
    }

    @Test
    void folioDeCasoSigueLaNumeracionDeLaWeb() {
        String p = "EYS-2026-";
        assertEquals("EYS-2026-0001", TamizajesSuite.siguienteFolio(p, List.of()));
        // Incluye los folios que vienen de tamizajes "WEB-EYS-…" (ya sin el prefijo WEB-) y no se confunde con basura.
        assertEquals("EYS-2026-0013", TamizajesSuite.siguienteFolio(p, List.of("EYS-2026-0003", "EYS-2026-0012", "EYS-2026-XX")));
    }

    @Test
    void erroresDeDatosNoSeReintentanSolos() {
        assertTrue(TamizajesSuite.esErrorDeDatos(new SQLException("único", "23505")));
        assertTrue(TamizajesSuite.esErrorDeDatos(new SQLException("texto largo", "22001")));
        assertFalse(TamizajesSuite.esErrorDeDatos(new SQLException("sin conexión", "08001")));
        assertFalse(TamizajesSuite.esErrorDeDatos(new SQLException("desconocido")));
    }
}
