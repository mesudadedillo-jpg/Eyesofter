package com.eyesofter.sincronizacion;

import com.eyesofter.clinica.ResultadoClinico;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnvioTamizajeTest {

    private static ResultadoClinico resultado(double od, double oi, int deficiencia) {
        ResultadoClinico r = new ResultadoClinico();
        r.registrarOjo(ResultadoClinico.Ojo.AMBOS, ResultadoClinico.ResultadoOjo.desdeLogMar(Math.min(od, oi)));
        r.registrarOjo(ResultadoClinico.Ojo.DERECHO, ResultadoClinico.ResultadoOjo.desdeLogMar(od));
        r.registrarOjo(ResultadoClinico.Ojo.IZQUIERDO, ResultadoClinico.ResultadoOjo.desdeLogMar(oi));
        r.registrarIshihara(5 - deficiencia, 5, deficiencia);
        return r;
    }

    @Test
    void semaforoSegunPrioridad() {
        assertEquals("VERDE", ColaSincronizacion.semaforo(resultado(0.0, 0.0, 0)));
        assertEquals("AMARILLO", ColaSincronizacion.semaforo(resultado(0.3, 0.0, 0)));
        assertEquals("AMARILLO", ColaSincronizacion.semaforo(resultado(0.0, 0.0, 2)));
        assertEquals("ROJO", ColaSincronizacion.semaforo(resultado(0.9, 0.0, 0)));
    }

    @Test
    void agudezaConFormatoDelContrato() {
        ResultadoClinico r = resultado(0.3, 1.2, 0);
        assertEquals("20/40", ColaSincronizacion.agudeza(r.getOjoDerecho()));
        assertNull(ColaSincronizacion.agudeza(r.getOjoIzquierdo()), "<20/200 no cabe en 20/NN: va en observaciones");
        assertTrue(ColaSincronizacion.observaciones(r).contains("<20/200"));
        assertFalse(ColaSincronizacion.observaciones(r).contains("LogMAR"), "sin términos técnicos para el tutor");
    }

    @Test
    void observacionesNoPasanDe500() {
        assertTrue(ColaSincronizacion.observaciones(resultado(0.9, 1.2, 3)).length() <= 500);
    }

    @Test
    void soloHttpsSalvoLocal() {
        assertNotNull(ClienteSuite.validarUrl("http://servidor.com"));
        assertNull(ClienteSuite.validarUrl("https://servidor.com"));
        assertNull(ClienteSuite.validarUrl("http://localhost:8080"));
    }

    @Test
    void cuerpoTamizajeLlevaCurpParaQueElServidorEncuentreAlAlumno() {
        var o = ColaSincronizacion.cuerpoTamizaje("F-1", " gola150310mhgmpna2 ", "", "2026-12-01", "ROJO", "20/40", null, "");
        assertNotNull(o, "sin matrícula pero con CURP válida sí se manda");
        assertEquals("GOLA150310MHGMPNA2", o.get("curp").getAsString());
        assertEquals("", o.get("matricula").getAsString());
        assertFalse(o.has("agudezaOjoIzquierdo"));
        assertFalse(o.has("observaciones"));

        var conMatricula = ColaSincronizacion.cuerpoTamizaje("F-2", "FOLIO-LOCAL", "A123", "2026-12-01", "VERDE", null, null, null);
        assertEquals("A123", conMatricula.get("matricula").getAsString());
        assertFalse(conMatricula.has("curp"), "un folio local que no es CURP no se manda como CURP");

        assertNull(ColaSincronizacion.cuerpoTamizaje("F-3", "NO-ES-CURP", " ", "2026-12-01", "VERDE", null, null, null));
    }
}
