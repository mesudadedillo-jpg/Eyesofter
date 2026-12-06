package com.eyesofter.sincronizacion;

import com.eyesofter.config.AppConfig;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pruebas de CONECTIVIDAD escritorio → servidor de EYESOFTER Suite (eyesofterandroid).
 *
 * Usan el cliente real del escritorio ({@link ClienteSuite}) contra un servidor que esté corriendo.
 * Sin la variable EYESOFTER_API_URL se omiten (para que "mvn test" no dependa de la red).
 *
 *  - Solo EYESOFTER_API_URL (p. ej. producción): pruebas públicas que no cambian datos
 *    (salud, rutas protegidas sin token → 401).
 *  - Además EYESOFTER_CUENTAS_PRUEBA=1: servidor local sembrado con las cuentas de prueba
 *    (enfermeria@eyesofter.mx / Eyesofter123!, 2FA desactivado): login, vinculación del equipo,
 *    grupos, búsqueda de alumnos, envío de tamizaje e incidencia. NUNCA contra producción.
 *
 * El folio enviado se puede fijar con EYESOFTER_FOLIO para que la prueba de la app lo busque
 * después en la cuenta del tutor (cadena escritorio → servidor → app).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ConectividadSuiteTest {

    private static final String URL = System.getenv("EYESOFTER_API_URL");
    private static final boolean CUENTAS = "1".equals(System.getenv("EYESOFTER_CUENTAS_PRUEBA"));
    private static final String FOLIO = System.getenv().getOrDefault("EYESOFTER_FOLIO", "CONECT-" + System.currentTimeMillis());

    private static String urlAnterior;
    private static String tokenAnterior;
    private static String tokenSesion;

    @BeforeAll
    static void configurar() {
        assumeTrue(URL != null && !URL.isBlank(), "EYESOFTER_API_URL no definida: se omiten las pruebas de conectividad");
        urlAnterior = AppConfig.URL_API_SUITE;
        tokenAnterior = AppConfig.TOKEN_EQUIPO;
        AppConfig.URL_API_SUITE = URL;
        AppConfig.TOKEN_EQUIPO = "";
    }

    @AfterAll
    static void restaurar() {
        if (urlAnterior != null) AppConfig.URL_API_SUITE = urlAnterior;
        if (tokenAnterior != null) AppConfig.TOKEN_EQUIPO = tokenAnterior;
    }

    // ---------- Públicas (seguras contra producción) ----------

    @Test @Order(1)
    void c01_servidorRespondeSalud() {
        ClienteSuite.Respuesta r = ClienteSuite.salud();
        assertEquals(200, r.codigo(), "GET /salud: " + r.cuerpo());
        JsonObject j = r.json();
        assertTrue(j.toString().toLowerCase().contains("ok") || j.has("estado") || j.has("base"), "cuerpo de salud: " + j);
    }

    @Test @Order(2)
    void c02_equipoSinTokenNoTieneAcceso() {
        AppConfig.TOKEN_EQUIPO = "";
        ClienteSuite.Respuesta r = ClienteSuite.equipo();
        assertEquals(401, r.codigo(), "GET /api/escritorio/equipo sin token debe ser 401: " + r.cuerpo());
        assertTrue(ClienteSuite.equipoNoVinculado(r));
    }

    @Test @Order(3)
    void c03_tokenFalsoEsRechazado() {
        AppConfig.TOKEN_EQUIPO = "token.que.no.existe";
        ClienteSuite.Respuesta r = ClienteSuite.enviarTamizaje("{\"folio\":\"X\"}");
        AppConfig.TOKEN_EQUIPO = "";
        assertEquals(401, r.codigo(), "un token inventado no debe poder enviar tamizajes: " + r.cuerpo());
    }

    // ---------- Con cuentas de prueba (solo servidor local) ----------

    @Test @Order(10)
    void c10_loginConCuentaDelPortal() {
        assumeTrue(CUENTAS, "EYESOFTER_CUENTAS_PRUEBA no activa");
        ClienteSuite.Respuesta r = ClienteSuite.login("enfermeria@eyesofter.mx", "Eyesofter123!", null);
        assertEquals(200, r.codigo(), "POST /api/login: " + r.cuerpo());
        tokenSesion = r.json().get("token").getAsString();
        assertFalse(tokenSesion.isBlank());
    }

    @Test @Order(11)
    void c11_contrasenaIncorrectaEs401() {
        assumeTrue(CUENTAS, "EYESOFTER_CUENTAS_PRUEBA no activa");
        ClienteSuite.Respuesta r = ClienteSuite.login("direccion@eyesofter.mx", "incorrecta", null);
        assertEquals(401, r.codigo(), r.cuerpo());
    }

    @Test @Order(12)
    void c12_vinculaElEquipoConLaSesion() {
        assumeTrue(CUENTAS && tokenSesion != null, "requiere login");
        ClienteSuite.Respuesta r = ClienteSuite.vincularConSesion(tokenSesion, "PC pruebas de conectividad");
        assertEquals(200, r.codigo(), "POST /api/escritorio/vinculaciones/sesion: " + r.cuerpo());
        JsonObject j = r.json();
        assertEquals("APROBADA", j.get("estado").getAsString());
        AppConfig.TOKEN_EQUIPO = j.get("token").getAsString();

        ClienteSuite.Respuesta eq = ClienteSuite.equipo();
        assertEquals(200, eq.codigo(), eq.cuerpo());
        assertEquals("enfermeria@eyesofter.mx", eq.json().get("usuario").getAsString());
    }

    @Test @Order(13)
    void c13_leeGruposYAlumnosDeLaEscuela() {
        assumeTrue(CUENTAS && !AppConfig.TOKEN_EQUIPO.isBlank(), "requiere equipo vinculado");
        List<ClienteSuite.GrupoPortal> grupos = ClienteSuite.grupos();
        assertFalse(grupos.isEmpty(), "la escuela sembrada tiene grupos");
        List<ClienteSuite.AlumnoPortal> alumnos = ClienteSuite.buscarAlumnos("A001");
        assertTrue(alumnos.stream().anyMatch(a -> "A001".equals(a.matricula())), "debe encontrar a A001: " + alumnos);
    }

    @Test @Order(14)
    void c14_enviaUnTamizajeYEsIdempotente() {
        assumeTrue(CUENTAS && !AppConfig.TOKEN_EQUIPO.isBlank(), "requiere equipo vinculado");
        String json = "{\"folio\":\"" + FOLIO + "\",\"matricula\":\"A001\",\"fecha\":\"" + java.time.LocalDate.now()
                + "\",\"semaforo\":\"AMARILLO\",\"agudezaOjoDerecho\":\"20/40\",\"agudezaOjoIzquierdo\":\"20/30\","
                + "\"observaciones\":\"Prueba de conectividad\"}";
        ClienteSuite.Respuesta r = ClienteSuite.enviarTamizaje(json);
        assertTrue(r.exito(), "POST /api/escritorio/tamizajes: " + r.codigo() + " " + r.cuerpo());
        ClienteSuite.Respuesta otraVez = ClienteSuite.enviarTamizaje(json);
        assertTrue(otraVez.exito(), "reenviar el mismo folio no debe fallar: " + otraVez.codigo() + " " + otraVez.cuerpo());
    }

    @Test @Order(15)
    void c15_matriculaInexistenteEs422() {
        assumeTrue(CUENTAS && !AppConfig.TOKEN_EQUIPO.isBlank(), "requiere equipo vinculado");
        String json = "{\"folio\":\"" + FOLIO + "-X\",\"matricula\":\"NOEXISTE9\",\"fecha\":\"" + java.time.LocalDate.now()
                + "\",\"semaforo\":\"VERDE\"}";
        ClienteSuite.Respuesta r = ClienteSuite.enviarTamizaje(json);
        assertEquals(422, r.codigo(), r.cuerpo());
        assertEquals("ALUMNO_DESCONOCIDO", r.clave());
    }

    @Test @Order(16)
    void c16_reportaIncidenciaDeSincronizacion() {
        assumeTrue(CUENTAS && !AppConfig.TOKEN_EQUIPO.isBlank(), "requiere equipo vinculado");
        ClienteSuite.Respuesta r = ClienteSuite.reportarIncidencia("Prueba de conectividad", 1, java.time.Instant.now().toString());
        assertTrue(r.exito(), "POST /api/escritorio/incidencias: " + r.codigo() + " " + r.cuerpo());
    }

    @Test @Order(17)
    void c17_laSesionDelPortalVeLoQueVeLaWeb() {
        assumeTrue(CUENTAS && tokenSesion != null, "requiere login");
        ClienteSuite.Respuesta r = ClienteSuite.conSesion(tokenSesion, "/api/notificaciones");
        assertEquals(200, r.codigo(), "GET /api/notificaciones con la sesión: " + r.cuerpo());
    }
}
