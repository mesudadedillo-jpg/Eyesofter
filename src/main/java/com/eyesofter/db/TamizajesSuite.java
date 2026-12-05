package com.eyesofter.db;

import com.eyesofter.config.AppConfig;
import com.eyesofter.seguridad.CifradoDatos;
import com.google.gson.JsonObject;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * FASE 4 de la conexión directa: los tamizajes se guardan directo en la base PostgreSQL del portal.
 *
 * <h2>¿Qué hace?</h2>
 * Lo mismo que hacía el servidor con {@code POST /api/escritorio/tamizajes} (ver API.md §13), pero
 * desde el escritorio y en <b>una sola transacción</b> (o se guarda todo o no se guarda nada):
 * <ol>
 *   <li>Si el folio ya existe, no hace nada (así un reintento nunca duplica — C-RC-11).</li>
 *   <li>Busca al alumno por plantel + matrícula. Si el paciente aún no está en el portal, lo sube
 *       primero con {@link AlumnosSuite#subirPaciente}.</li>
 *   <li>Guarda el tamizaje <b>cifrado</b> (agudezas y observaciones) en la campaña vigente del plantel.</li>
 *   <li>Si es amarillo o rojo abre un caso (expediente) con el mismo folio {@code EYS-AAAA-NNNN} que usa la web;
 *       si el alumno ya tiene un caso abierto, le agrega el tamizaje a su línea de tiempo.</li>
 *   <li>Deja el aviso al tutor en {@code notificaciones} (el servidor Ktor lo entrega por push). Si el tutor no
 *       tiene cuenta, alerta a Enfermería del plantel.</li>
 * </ol>
 *
 * <h2>¿Por qué se copian las reglas del portal?</h2>
 * El portal valida en C#, no en la base. Si el escritorio escribiera "a su manera", la web luego no podría
 * mostrar o editar esos datos. Por eso los textos de la línea de tiempo, los nombres de los estados
 * ("Abierto", "Tamizaje", "AvisoTutor") y el folio se escriben exactamente igual que en
 * {@code CasosController.Create} y {@code Expedientes.GenerarFolioAsync}.
 */
public final class TamizajesSuite {

    private TamizajesSuite() { }

    /** Qué debe hacer la cola con el envío después de intentar guardarlo. */
    public enum Tipo {
        /** Quedó guardado en el portal (o ya estaba). */
        GUARDADO,
        /** Hay un problema de datos: reintentar solo no lo arregla, el operador debe corregirlo. */
        ATENCION,
        /** Falló la conexión: se reintenta solo más tarde. */
        REINTENTAR
    }

    public record Resultado(Tipo tipo, String mensaje, String casoFolio) { }

    /** Datos del alumno en el portal que se necesitan para el caso y los avisos. */
    private record AlumnoPortal(int id, String nombre, String nombreCompleto, int tutorId) { }

    // =========================================================================
    // Guardar un tamizaje
    // =========================================================================

    /**
     * Guarda en el portal el tamizaje de la cola.
     *
     * @param semaforoCola  "VERDE", "AMARILLO" o "ROJO" (así lo guarda la cola local)
     * @param fecha         fecha del tamizaje, "AAAA-MM-DD"
     */
    public static Resultado guardar(String folio, String curp, String fecha, String semaforoCola,
                                    String agudezaOd, String agudezaOi, String observaciones) {
        if (!AlumnosSuite.activa()) return new Resultado(Tipo.REINTENTAR, "La conexión directa no está configurada.", null);

        String semaforo = semaforoPortal(semaforoCola);
        if (semaforo == null) return new Resultado(Tipo.ATENCION, "Semáforo no válido: " + semaforoCola, null);
        LocalDate dia;
        try { dia = LocalDate.parse(fecha); } catch (RuntimeException e) {
            return new Resultado(Tipo.ATENCION, "La fecha del tamizaje no es válida: " + fecha, null);
        }

        // ---- 1. Matrícula: si el paciente nunca se subió al portal, se sube ahora ----
        String matricula = matriculaLocal(curp);
        if (matricula == null || matricula.isBlank()) {
            AlumnosSuite.Resultado subida = AlumnosSuite.subirPaciente(curp);
            if (!subida.ok()) return new Resultado(Tipo.ATENCION, "Antes hay que guardar al alumno en el portal: " + subida.mensaje(), null);
            matricula = matriculaLocal(curp);
            if (matricula == null || matricula.isBlank())
                // Pasa con personas fuera de edad escolar (subirPaciente las deja solo en el escritorio).
                return new Resultado(Tipo.ATENCION, subida.mensaje(), null);
        }

        CifradoDatos cifrado;
        try {
            cifrado = new CifradoDatos(AppConfig.CLAVE_DATOS_SUITE);
        } catch (RuntimeException e) {
            return new Resultado(Tipo.ATENCION, "La llave de cifrado guardada no es válida. Revísela en Configuración.", null);
        }

        // ---- 2. Todo en una transacción de Postgres ----
        try (Connection suite = BaseDatosSuite.abrirConexion()) {
            suite.setAutoCommit(false);
            try {
                Resultado r = guardarEnTransaccion(suite, cifrado, folio, matricula, dia, semaforo, agudezaOd, agudezaOi, observaciones);
                if (r.tipo() == Tipo.GUARDADO) suite.commit(); else suite.rollback();
                return r;
            } catch (SQLException | RuntimeException e) {
                suite.rollback();
                throw e;
            }
        } catch (SQLException e) {
            return new Resultado(esErrorDeDatos(e) ? Tipo.ATENCION : Tipo.REINTENTAR, BaseDatosSuite.explicar(e), null);
        }
    }

    private static Resultado guardarEnTransaccion(Connection suite, CifradoDatos cifrado, String folio, String matricula,
                                                  LocalDate dia, String semaforo, String od, String oi, String obs) throws SQLException {
        // ---- a) Idempotencia: ¿ya se había recibido este folio? ----
        try (PreparedStatement p = suite.prepareStatement(
                "SELECT t.id, (SELECT c.folio FROM casos c WHERE c.tamizaje_id = t.id LIMIT 1) FROM tamizajes t WHERE t.folio = ?")) {
            p.setString(1, folio);
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) return new Resultado(Tipo.GUARDADO, "Ya estaba en el portal (" + folio + ").", r.getString(2));
            }
        }

        // ---- b) Alumno del plantel de este equipo ----
        AlumnoPortal alumno = buscarAlumno(suite, matricula);
        if (alumno == null)
            return new Resultado(Tipo.ATENCION, "El portal no tiene un alumno con la matrícula " + matricula
                    + " en el plantel de este equipo. Corríjala o dé de alta al alumno.", null);

        // ---- c) Tamizaje cifrado en la campaña vigente ----
        Integer campana = campanaVigente(suite, dia);
        int tamizajeId;
        try (PreparedStatement p = suite.prepareStatement(
                "INSERT INTO tamizajes (folio, alumno_id, campana_id, fecha, semaforo, agudeza_ojo_derecho, agudeza_ojo_izquierdo, "
                        + "observaciones, origen, recibido_en) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'escritorio', now()) RETURNING id")) {
            p.setString(1, folio);
            p.setInt(2, alumno.id());
            p.setObject(3, campana);
            p.setDate(4, Date.valueOf(dia));
            p.setString(5, semaforo);
            p.setString(6, od == null ? null : cifrado.cifrar(od));
            p.setString(7, oi == null ? null : cifrado.cifrar(oi));
            p.setString(8, obs == null || obs.isBlank() ? null : cifrado.cifrar(obs));
            try (ResultSet r = p.executeQuery()) { r.next(); tamizajeId = r.getInt(1); }
        }

        // ---- d) Caso: abrir uno nuevo o actualizar el abierto ----
        String descripcionTamizaje = "Tamizaje Snellen: OD " + (od == null ? "sin dato" : od) + ", OI " + (oi == null ? "sin dato" : oi)
                + ". Semáforo " + semaforo + ".";
        Integer casoId = null;
        String casoFolio = null;
        boolean casoNuevo = false;
        try (PreparedStatement p = suite.prepareStatement(
                "SELECT id, folio, semaforo FROM casos WHERE alumno_id = ? AND estado <> 'Cerrado' ORDER BY id DESC LIMIT 1")) {
            p.setInt(1, alumno.id());
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) {
                    // Regla del portal: un alumno solo puede tener UN caso activo. El tamizaje nuevo se suma a su línea de tiempo.
                    casoId = r.getInt(1);
                    casoFolio = r.getString(2);
                    String semaforoCaso = r.getString(3);
                    evento(suite, cifrado, casoId, "Tamizaje", dia, descripcionTamizaje, "escritorio");
                    // SUPOSICIÓN: si el tamizaje nuevo sale peor (rojo sobre amarillo), el caso sube de color;
                    // nunca se baja solo, porque bajar un caso es decisión de Enfermería.
                    if (gravedad(semaforo) > gravedad(semaforoCaso)) {
                        try (PreparedStatement u = suite.prepareStatement("UPDATE casos SET semaforo = ? WHERE id = ?")) {
                            u.setString(1, semaforo);
                            u.setInt(2, casoId);
                            u.executeUpdate();
                        }
                        evento(suite, cifrado, casoId, "Seguimiento", dia,
                                "Semáforo cambió de " + semaforoCaso + " a " + semaforo + ".", "escritorio");
                    }
                }
            }
        }
        if (casoId == null && !semaforo.equals("Verde")) {
            casoFolio = generarFolioCaso(suite);
            try (PreparedStatement p = suite.prepareStatement(
                    "INSERT INTO casos (folio, alumno_id, semaforo, estado, fecha_deteccion, agudeza_ojo_derecho, agudeza_ojo_izquierdo, "
                            + "observaciones, registrado_por, tamizaje_id) VALUES (?, ?, ?, 'Abierto', ?, ?, ?, ?, 'escritorio', ?) RETURNING id")) {
                p.setString(1, casoFolio);
                p.setInt(2, alumno.id());
                p.setString(3, semaforo);
                p.setDate(4, Date.valueOf(dia));
                // SUPOSICIÓN: el caso exige las dos agudezas en formato 20/NN. Si un ojo no alcanzó a leer ni la
                // letra más grande, se registra 20/200 (la peor línea) y las observaciones lo explican.
                p.setString(5, cifrado.cifrar(od == null ? "20/200" : od));
                p.setString(6, cifrado.cifrar(oi == null ? "20/200" : oi));
                p.setString(7, obs == null || obs.isBlank() ? null : cifrado.cifrar(obs));
                p.setInt(8, tamizajeId);
                try (ResultSet r = p.executeQuery()) { r.next(); casoId = r.getInt(1); }
            }
            evento(suite, cifrado, casoId, "Tamizaje", dia, descripcionTamizaje, "escritorio");
            casoNuevo = true;
        }

        // ---- e) Avisos: al tutor; si no tiene cuenta, a Enfermería ----
        JsonObject datos = new JsonObject();
        datos.addProperty("ruta", "tamizaje/" + tamizajeId);
        datos.addProperty("tamizajeId", String.valueOf(tamizajeId));
        datos.addProperty("alumno", alumno.nombreCompleto());
        if (casoId != null) datos.addProperty("casoId", String.valueOf(casoId));
        List<String> tutores = cuentasDelTutor(suite, alumno.tutorId());
        for (String usuario : tutores)
            notificar(suite, usuario, "RESULTADO_TAMIZAJE", "Resultado del tamizaje visual",
                    "Ya está disponible el resultado del tamizaje visual de " + alumno.nombre() + ". Tócala para verlo.", datos);
        if (tutores.isEmpty()) {
            for (String usuario : cuentasDeEnfermeria(suite))
                // SUPOSICIÓN: título y texto de la alerta; el portal no tiene uno fijo para este caso.
                notificar(suite, usuario, "ALERTA_ENFERMERIA", "Tutor sin cuenta",
                        "Llegó el tamizaje de " + alumno.nombreCompleto() + " (semáforo " + semaforo
                                + "), pero su tutor no tiene cuenta en el sistema. Avísale por teléfono.", datos);
        }
        if (casoNuevo)
            evento(suite, cifrado, casoId, "AvisoTutor", dia, tutores.isEmpty()
                    ? "El tutor no tiene cuenta: avísale por teléfono."
                    : "Se notificó el resultado al tutor por la app y el portal.", "sistema");

        String texto = "Guardado en el portal: " + folio + (casoFolio != null ? " · caso " + casoFolio : "")
                + (tutores.isEmpty() ? " · el tutor no tiene cuenta, se avisó a Enfermería." : " · se avisó al tutor.");
        return new Resultado(Tipo.GUARDADO, texto, casoFolio);
    }

    // =========================================================================
    // Aviso de falla de sincronización (antes: POST /api/escritorio/incidencias)
    // =========================================================================

    /** Avisa a Enfermería del plantel que hay tamizajes sin enviar. Devuelve cuántas cuentas se avisaron (-1 = falló). */
    public static int avisarIncidencia(String mensaje, int pendientes, String desde) {
        if (!AlumnosSuite.activa()) return -1;
        try (Connection suite = BaseDatosSuite.abrirConexion()) {
            JsonObject datos = new JsonObject();
            datos.addProperty("pendientes", String.valueOf(pendientes));
            datos.addProperty("desde", desde);
            datos.addProperty("equipo", AppConfig.NOMBRE_EQUIPO);
            List<String> cuentas = cuentasDeEnfermeria(suite);
            for (String u : cuentas)
                notificar(suite, u, "ALERTA_ENFERMERIA", "Falla de sincronización", mensaje + " Equipo: " + AppConfig.NOMBRE_EQUIPO + ".", datos);
            return cuentas.size();
        } catch (SQLException e) {
            return -1;
        }
    }

    // =========================================================================
    // Ayudantes
    // =========================================================================

    /** "VERDE" → "Verde" (el portal guarda el enum de C# con su nombre tal cual). */
    public static String semaforoPortal(String cola) {
        if (cola == null) return null;
        return switch (cola.trim().toUpperCase(Locale.ROOT)) {
            case "VERDE" -> "Verde";
            case "AMARILLO" -> "Amarillo";
            case "ROJO" -> "Rojo";
            default -> null;
        };
    }

    static int gravedad(String semaforo) {
        if (semaforo == null) return 0;
        return switch (semaforo) { case "Rojo" -> 3; case "Amarillo" -> 2; case "Verde" -> 1; default -> 0; };
    }

    /**
     * Siguiente folio de caso "EYS-AAAA-NNNN", igual que {@code Expedientes.GenerarFolioAsync} del portal:
     * el candado {@code pg_advisory_xact_lock} hace que si la web y el escritorio crean un caso al mismo
     * tiempo, uno espere al otro y no salgan dos folios iguales. El candado se suelta solo al terminar la transacción.
     */
    static String generarFolioCaso(Connection suite) throws SQLException {
        try (PreparedStatement p = suite.prepareStatement("SELECT pg_advisory_xact_lock(hashtext('folio-caso'))")) { p.execute(); }
        String prefijo = "EYS-" + LocalDate.now().getYear() + "-";
        List<String> folios = new ArrayList<>();
        try (PreparedStatement p = suite.prepareStatement(
                "SELECT folio FROM casos WHERE folio LIKE ? UNION ALL SELECT substring(folio from 5) FROM tamizajes WHERE folio LIKE ?")) {
            p.setString(1, prefijo + "%");
            p.setString(2, "WEB-" + prefijo + "%");
            try (ResultSet r = p.executeQuery()) { while (r.next()) folios.add(r.getString(1)); }
        }
        return siguienteFolio(prefijo, folios);
    }

    /** Parte pura (sin base) del cálculo del folio, para poder probarla. */
    static String siguienteFolio(String prefijo, List<String> folios) {
        int max = 0;
        for (String f : folios) {
            try { max = Math.max(max, Integer.parseInt(f.substring(prefijo.length()))); } catch (RuntimeException ignored) { }
        }
        return prefijo + String.format("%04d", max + 1);
    }

    private static String matriculaLocal(String curp) {
        if (curp == null) return null;
        try (Connection local = GestorBaseDatos.abrirConexion()) {
            AlumnosSuite.asegurarTablas(local);
            try (PreparedStatement p = local.prepareStatement("SELECT matricula FROM paciente_matricula WHERE curp = ?")) {
                p.setString(1, curp.trim().toUpperCase(Locale.ROOT));
                try (ResultSet r = p.executeQuery()) { return r.next() ? r.getString(1) : null; }
            }
        } catch (SQLException e) {
            return null;
        }
    }

    private static AlumnoPortal buscarAlumno(Connection suite, String matricula) throws SQLException {
        try (PreparedStatement p = suite.prepareStatement(
                "SELECT id, nombre, apellidos, tutor_id FROM alumnos WHERE plantel_id = ? AND matricula = ?")) {
            p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
            p.setString(2, matricula.toUpperCase(Locale.ROOT));
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return null;
                String nombre = r.getString(2), apellidos = r.getString(3);
                return new AlumnoPortal(r.getInt(1), nombre, (nombre + " " + (apellidos == null ? "" : apellidos)).trim(), r.getInt(4));
            }
        }
    }

    /** Campaña del plantel que abarca la fecha del tamizaje (o null si no hay ninguna). */
    private static Integer campanaVigente(Connection suite, LocalDate dia) throws SQLException {
        try (PreparedStatement p = suite.prepareStatement(
                "SELECT id FROM campanas WHERE plantel_id = ? AND fecha_inicio <= ? AND (fecha_fin IS NULL OR fecha_fin >= ?) "
                        + "ORDER BY fecha_inicio DESC LIMIT 1")) {
            p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
            p.setDate(2, Date.valueOf(dia));
            p.setDate(3, Date.valueOf(dia));
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getInt(1) : null; }
        }
    }

    /** Un renglón de la línea de tiempo del caso (la descripción va cifrada, como en el portal). */
    private static void evento(Connection suite, CifradoDatos cifrado, int casoId, String tipo, LocalDate dia,
                               String descripcion, String registradoPor) throws SQLException {
        try (PreparedStatement p = suite.prepareStatement(
                "INSERT INTO eventos_caso (caso_id, tipo, fecha, descripcion, registrado_por) VALUES (?, ?, ?, ?, ?)")) {
            p.setInt(1, casoId);
            p.setString(2, tipo);
            p.setDate(3, Date.valueOf(dia));
            p.setString(4, cifrado.cifrar(descripcion));
            p.setString(5, registradoPor);
            p.executeUpdate();
        }
    }

    private static List<String> cuentasDelTutor(Connection suite, int tutorId) throws SQLException {
        List<String> cuentas = new ArrayList<>();
        try (PreparedStatement p = suite.prepareStatement("SELECT id FROM asp_net_users WHERE tutor_id = ? AND activo")) {
            p.setInt(1, tutorId);
            try (ResultSet r = p.executeQuery()) { while (r.next()) cuentas.add(r.getString(1)); }
        }
        return cuentas;
    }

    /** Cuentas activas con rol Enfermería asignadas al plantel de este equipo (como APersonalDeLaEscuelaAsync). */
    private static List<String> cuentasDeEnfermeria(Connection suite) throws SQLException {
        List<String> cuentas = new ArrayList<>();
        try (PreparedStatement p = suite.prepareStatement(
                "SELECT DISTINCT u.id FROM asp_net_users u "
                        + "JOIN usuario_planteles up ON up.usuario_id = u.id "
                        + "JOIN asp_net_user_roles ur ON ur.user_id = u.id "
                        + "JOIN asp_net_roles ro ON ro.id = ur.role_id "
                        + "WHERE up.plantel_id = ? AND ro.name = 'Enfermeria' AND u.activo")) {
            p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
            try (ResultSet r = p.executeQuery()) { while (r.next()) cuentas.add(r.getString(1)); }
        }
        return cuentas;
    }

    /**
     * Inserta un aviso igual que {@code Notificador.AUsuario} del portal. {@code pendiente_envio = true} hace que
     * el servidor Ktor lo mande por push a la app; en el portal aparece en la campana de avisos.
     */
    private static void notificar(Connection suite, String usuarioId, String tipo, String titulo, String mensaje,
                                  JsonObject datos) throws SQLException {
        UUID id = UUID.randomUUID();
        JsonObject d = datos.deepCopy();
        if (!d.has("ruta")) d.addProperty("ruta", "notificacion/" + id);
        try (PreparedStatement p = suite.prepareStatement(
                "INSERT INTO notificaciones (id, usuario_id, tipo, titulo, mensaje, datos, creada_en, recordatorios, "
                        + "ultimo_aviso_en, pendiente_envio, envio_es_recordatorio) "
                        + "VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), now(), 0, now(), true, false)")) {
            p.setObject(1, id);
            p.setString(2, usuarioId);
            p.setString(3, tipo);
            p.setString(4, recortar(titulo, 120));
            p.setString(5, recortar(mensaje, 600));
            p.setString(6, d.toString());
            p.executeUpdate();
        }
    }

    private static String recortar(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 1) + "…"; }

    /**
     * ¿El error es de los datos (reintentar no sirve) o de la conexión (reintentar sí sirve)?
     * En PostgreSQL los códigos 22xxx son datos inválidos y 23xxx son reglas de la base (llaves, únicos, CHECK).
     */
    static boolean esErrorDeDatos(SQLException e) {
        String estado = e.getSQLState();
        return estado != null && (estado.startsWith("22") || estado.startsWith("23"));
    }
}
