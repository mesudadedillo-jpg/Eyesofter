package com.eyesofter.sincronizacion;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** El escritorio entiende las respuestas del servidor tal como las define docs/API.md. */
class DatosPortalTest {

    @Test
    void leeLaBandejaDelPortal() {
        var b = DatosPortal.bandeja("""
                {"noLeidas":1,"notificaciones":[
                 {"id":"6f1c","tipo":"ALERTA_ENFERMERIA","titulo":"Falla de sincronización","mensaje":"…",
                  "datos":{"ruta":"seguimiento"},"creadaEn":"2026-11-19T15:04:05Z","leidaEn":null},
                 {"id":"7a2d","tipo":"AVISO","titulo":"Junta","mensaje":"Mañana","datos":{},"creadaEn":"2026-11-18T10:00:00Z","leidaEn":"2026-11-18T11:00:00Z"}]}
                """);
        assertEquals(1, b.noLeidas());
        assertEquals(2, b.avisos().size());
        assertFalse(b.avisos().get(0).leida());
        assertTrue(b.avisos().get(1).leida());
    }

    @Test
    void leeTamizajesSeguimientoYComprobantes() {
        var t = DatosPortal.tamizajes("""
                [{"id":"12","folio":"ESC-2026-0451","alumnoId":1,"alumnoNombre":"Ana López","grado":"3","grupo":"B",
                  "fecha":"2026-11-19","semaforo":"ROJO","semaforoTexto":"Atención urgente requerida","observaciones":"","campana":null,"caso":null}]
                """);
        assertEquals("Ana López", t.get(0).alumno());
        assertEquals("3° B", t.get(0).gradoGrupo());
        assertEquals("", t.get(0).campana());

        var s = DatosPortal.seguimiento("""
                [{"notificacionId":"n1","tutor":"tutor@eyesofter.mx","alumno":"Ana López","tamizajeId":"12",
                  "creadaEn":"2026-11-19T15:04:05Z","leidaEn":null,"recordatoriosEnviados":2,"entregadaPor":["push","correo"]}]
                """);
        assertFalse(s.get(0).leida());
        assertEquals(2, s.get(0).recordatorios());
        assertEquals(2, s.get(0).entregadaPor().size());

        var c = DatosPortal.comprobantes("""
                [{"id":"3f2a","tamizajeId":"12","casoId":5,"alumno":"Ana López","tutor":"tutor@eyesofter.mx","tipo":"RECETA",
                  "contentType":"image/jpeg","tamanoBytes":482113,"subidoEn":"2026-11-20T10:00:00Z","estado":"PENDIENTE"}]
                """);
        assertEquals("PENDIENTE", c.get(0).estado());
    }

    @Test
    void respuestasRarasNoTruenan() {
        assertTrue(DatosPortal.tamizajes("{\"error\":\"x\"}").isEmpty());
        assertTrue(DatosPortal.seguimiento("no es json").isEmpty());
        assertEquals(0, DatosPortal.bandeja(null).noLeidas());
    }

    @Test
    void sinSesionNoSeConsultaNada() {
        var r = DatosPortal.consultar("");
        assertFalse(r.exito());
        assertFalse(r.sesionVencida());
    }
}
