package com.eyesofter.sincronizacion;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosticoPortalTest {

    private static final DatosPortal.Instantanea BIEN =
            new DatosPortal.Instantanea(new DatosPortal.Bandeja(0, List.of()), List.of(), List.of(), List.of(), "", false);

    private static ClienteSuite.Respuesta equipo(String json) { return new ClienteSuite.Respuesta(200, json); }

    private static DiagnosticoPortal.Resultado evaluar(String correo, boolean enLinea, DatosPortal.Instantanea d,
                                                       ClienteSuite.Respuesta eq, Integer grupos) {
        return DiagnosticoPortal.evaluar(new DiagnosticoPortal.Entrada(correo, enLinea, d, eq, grupos, grupos == null ? "falla" : ""));
    }

    @Test
    void todoBienConAlumnos() {
        var r = evaluar("enf@x.mx", true, BIEN,
                equipo("{\"usuario\":\"enf@x.mx\",\"escuelas\":[{\"id\":1,\"nombre\":\"Primaria BJ\",\"alumnos\":40}]}"), 3);
        assertEquals(DiagnosticoPortal.Nivel.OK, r.nivel());
        assertTrue(r.texto().contains("Primaria BJ"));
        assertTrue(r.texto().contains("3 grupos"));
    }

    @Test
    void escuelaSinAlumnosLoDiceYExplicaQueHacer() {
        var r = evaluar("enf@x.mx", true, BIEN,
                equipo("{\"usuario\":\"enf@x.mx\",\"escuelas\":[{\"id\":1,\"nombre\":\"Primaria BJ\",\"alumnos\":0}]}"), 0);
        assertEquals(DiagnosticoPortal.Nivel.AVISO, r.nivel());
        assertTrue(r.texto().contains("«Primaria BJ» todavía no tiene alumnos"));
        assertTrue(r.queHacer().contains("con qué correo entró"));
    }

    @Test
    void cuentaSinEscuela() {
        var r = evaluar("enf@x.mx", true, BIEN, equipo("{\"usuario\":\"enf@x.mx\",\"escuelas\":[]}"), 0);
        assertEquals(DiagnosticoPortal.Nivel.ERROR, r.nivel());
        assertTrue(r.queHacer().contains("asignarle una escuela"));
    }

    @Test
    void equipoConectadoPorOtraCuenta() {
        var r = evaluar("enf@x.mx", true, BIEN,
                equipo("{\"usuario\":\"dir@x.mx\",\"escuelas\":[{\"id\":1,\"nombre\":\"Primaria BJ\",\"alumnos\":5}]}"), 1);
        assertEquals(DiagnosticoPortal.Nivel.AVISO, r.nivel());
        assertTrue(r.texto().contains("lo conectó dir@x.mx"));
    }

    @Test
    void sinSesionEnLineaOEquipo() {
        assertEquals("Entró sin conexión", evaluar("enf@x.mx", false, BIEN, null, null).titulo());
        assertEquals("No hay sesión del portal", evaluar(null, false, null, null, null).titulo());
        assertEquals("Falta conectar el equipo a la escuela", evaluar("enf@x.mx", true, BIEN, null, null).titulo());
        var vencida = DatosPortal.Instantanea.fallo("x", true);
        assertEquals("La sesión ya no es válida", evaluar("enf@x.mx", true, vencida, null, null).titulo());
        var revocado = new ClienteSuite.Respuesta(401, "{\"codigo\":\"EQUIPO_NO_VINCULADO\",\"error\":\"x\"}");
        assertEquals("Hay que volver a conectar el equipo", evaluar("enf@x.mx", true, BIEN, revocado, null).titulo());
    }

    @Test
    void servidorAnteriorSinEscuelasUsaLosGrupos() {
        assertEquals(DiagnosticoPortal.Nivel.AVISO, evaluar("enf@x.mx", true, BIEN, equipo("{\"usuario\":\"enf@x.mx\"}"), 0).nivel());
        assertEquals(DiagnosticoPortal.Nivel.OK, evaluar("enf@x.mx", true, BIEN, equipo("{\"usuario\":\"enf@x.mx\"}"), 2).nivel());
    }
}
