package com.eyesofter.sincronizacion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Envío de tamizajes anteriores (fase 4): folio fijo y semáforo de una evaluación guardada. */
class TamizajesAnterioresTest {

    @Test
    void mismoTamizajeDaSiempreElMismoFolio() {
        String a = ColaSincronizacion.folioHistorico("ROVA010101HHGMRNA1", "2026-11-03 10:15:00");
        assertEquals(a, ColaSincronizacion.folioHistorico("rova010101hhgmrna1", "2026-11-03 10:15:00"));
        assertNotEquals(a, ColaSincronizacion.folioHistorico("ROVA010101HHGMRNA1", "2026-11-03 10:16:00"));
        assertTrue(a.matches("ESC-H-[0-9A-F]{12}"));
        assertTrue(a.length() <= 40, "cabe en tamizajes.folio varchar(40)");
    }

    @Test
    void semaforoSaleDeLaRecomendacionGuardada() {
        assertEquals("ROJO", ColaSincronizacion.semaforoGuardado("Se detectó una agudeza visual marcadamente reducida. …", 0.0, 0.0, 0));
        assertEquals("AMARILLO", ColaSincronizacion.semaforoGuardado("Se identificaron hallazgos de agudeza …", null, null, 0));
        assertEquals("AMARILLO", ColaSincronizacion.semaforoGuardado("El tamiz cromático mostró …", null, null, 0));
        assertEquals("VERDE", ColaSincronizacion.semaforoGuardado("No se identificaron banderas automáticas …", 0.5, 0.5, 0));
    }

    @Test
    void sinRecomendacionReconocibleSeUsanLosLogMar() {
        assertEquals("ROJO", ColaSincronizacion.semaforoGuardado("editada a mano", 0.9, 0.0, 0));
        assertEquals("AMARILLO", ColaSincronizacion.semaforoGuardado(null, 0.3, 0.3, 0));
        assertEquals("AMARILLO", ColaSincronizacion.semaforoGuardado(null, 0.0, 0.2, 0));   // diferencia entre ojos
        assertEquals("AMARILLO", ColaSincronizacion.semaforoGuardado(null, 0.0, 0.0, 3));   // colores
        assertEquals("VERDE", ColaSincronizacion.semaforoGuardado(null, 0.1, 0.0, 0));
    }
}
