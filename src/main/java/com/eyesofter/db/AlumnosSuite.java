package com.eyesofter.db;

import com.eyesofter.config.AppConfig;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * FASE 2 de la conexión directa: alumnos y tutores en la base PostgreSQL del portal.
 *
 * <h2>¿Cómo trabaja?</h2>
 * El escritorio sigue teniendo su base SQLite, porque el resto de la aplicación (evaluaciones,
 * reportes PDF, agenda) usa la CURP del paciente como llave. Esta clase hace de "puente":
 * <ul>
 *   <li><b>Subir</b> ({@link #subirPaciente}): cada vez que se registra o edita un paciente en el
 *       escritorio, se guarda también en las tablas {@code alumnos} y {@code tutores} del portal.</li>
 *   <li><b>Bajar</b> ({@link #descargar}): cada 2 minutos, y al iniciar, se copian a SQLite los
 *       alumnos que el portal tiene en el plantel de este equipo (por ejemplo, los dados de alta en la web).</li>
 * </ul>
 *
 * <h2>¿Cómo se sabe qué paciente es qué alumno?</h2>
 * El portal identifica a cada alumno por su <b>matrícula</b> (no guarda CURP) y el escritorio por su
 * <b>CURP</b>. La tabla local {@code paciente_matricula} (que ya existía) une las dos. Para los tutores se
 * crea la tabla local {@code tutor_portal} (CURP del tutor en el escritorio ↔ id del tutor en el portal).
 * Un alumno que solo existe en el portal entra al escritorio usando su matrícula como "CURP" (así ya lo
 * hacía la jornada por grupo).
 *
 * <h2>Reglas del portal que se respetan</h2>
 * El portal valida en C#, no en la base, así que aquí se repiten sus reglas para no guardar datos que
 * la web luego no pueda editar: nombre y apellidos, fecha de nacimiento, edad de 5 a 17 años, nivel
 * Primaria/Secundaria, grado 1–6 (1–3 en secundaria), grupo A–F, matrícula de 6 a 12 letras/números,
 * teléfono del tutor de 10 dígitos.
 */
public final class AlumnosSuite {

    private AlumnosSuite() { }

    /** Resultado de una operación: si se hizo y un mensaje para mostrar al operador. */
    public record Resultado(boolean ok, String mensaje) {
        static Resultado bien(String m) { return new Resultado(true, m); }
        static Resultado mal(String m) { return new Resultado(false, m); }
    }

    /** El último mensaje (para que las pantallas expliquen por qué algo no se guardó en el portal). */
    private static volatile String ultimoMensaje = "";
    public static String getUltimoMensaje() { return ultimoMensaje; }

    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static ScheduledExecutorService programador;

    /** ¿Está activa la conexión directa (dirección guardada y plantel elegido)? */
    public static boolean activa() {
        return BaseDatosSuite.estaConfigurada() && AppConfig.PLANTEL_ID_SUITE > 0;
    }

    // =========================================================================
    // Tabla local de enlace tutor ↔ portal
    // =========================================================================

    static void asegurarTablas(Connection local) throws SQLException {
        try (Statement s = local.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS tutor_portal (curp_tutor TEXT PRIMARY KEY, tutor_id INTEGER NOT NULL)");
            // Misma tabla que crea ColaSincronizacion; se repite por si esta clase corre primero.
            s.execute("CREATE TABLE IF NOT EXISTS paciente_matricula (curp TEXT PRIMARY KEY, matricula TEXT NOT NULL)");
        }
    }

    private static String leerTexto(Connection local, String sql, String parametro) throws SQLException {
        try (PreparedStatement p = local.prepareStatement(sql)) {
            p.setString(1, parametro);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getString(1) : null; }
        }
    }

    private static void guardarEnlace(Connection local, String sql, String a, Object b) throws SQLException {
        try (PreparedStatement p = local.prepareStatement(sql)) {
            p.setString(1, a);
            p.setObject(2, b);
            p.executeUpdate();
        }
    }

    // =========================================================================
    // SUBIR: escritorio → portal
    // =========================================================================

    /**
     * Guarda en el portal al paciente (y a su tutor) tal como está ahora en el SQLite local.
     * Si no hay conexión directa no hace nada y responde "bien".
     */
    public static Resultado subirPaciente(String curp) {
        if (!activa()) return recordar(Resultado.bien("Sin conexión directa: guardado solo en este equipo."));
        if (curp == null || curp.isBlank()) return recordar(Resultado.mal("Falta la CURP del paciente."));
        String curpNorm = curp.trim().toUpperCase(Locale.ROOT);

        GestorBaseDatos.PacienteInfo p = GestorBaseDatos.buscarPacientePorCurp(curpNorm);
        if (p == null) return recordar(Resultado.mal("El paciente no está en la base local."));

        // ---- 1. Validar y traducir los datos con las reglas del portal ----
        String[] nombre = separarNombre(p.nombre);
        if (nombre == null) return recordar(Resultado.mal("Escriba nombre y apellidos del alumno (el portal los pide por separado)."));

        LocalDate nacimiento = fechaNacimiento(p.fechaNacimiento, curpNorm);
        if (nacimiento == null)
            return recordar(Resultado.mal("Falta la fecha de nacimiento del alumno (o una CURP válida de la que tomarla)."));
        int edad = Period.between(nacimiento, LocalDate.now()).getYears();
        if (edad < 5 || edad > 17)
            // SUPOSICIÓN: una persona fuera de edad escolar no es alumno; se queda solo en el escritorio.
            return recordar(Resultado.bien("Tiene " + edad + " años: no es alumno de primaria o secundaria, se guardó solo en este equipo."));

        Grado grado = interpretarGrado(p.gradoGrupo);
        if (grado == null)
            return recordar(Resultado.mal("Escriba el grado como en el portal, por ejemplo \"3° B - Primaria\" (grado 1–6, grupo A–F; secundaria hasta 3°)."));

        if (p.curpTutor == null || p.curpTutor.isBlank())
            return recordar(Resultado.mal("El portal exige un tutor para cada alumno."));
        String[] nombreTutor = separarNombre(p.nombreTutor);
        if (nombreTutor == null) return recordar(Resultado.mal("Escriba nombre y apellidos del tutor."));
        String telefono = p.telefonoTutor == null ? "" : p.telefonoTutor.replaceAll("\\D", "");
        if (telefono.length() != 10) return recordar(Resultado.mal("El teléfono del tutor debe tener 10 dígitos."));
        String correo = p.correoTutor == null || p.correoTutor.isBlank() ? null : p.correoTutor.trim();

        // ---- 2. Escribir en Postgres (en una transacción: o se guarda todo o nada) ----
        try (Connection local = GestorBaseDatos.abrirConexion();
             Connection suite = BaseDatosSuite.abrirConexion()) {
            asegurarTablas(local);
            suite.setAutoCommit(false);
            try {
                int tutorId = guardarTutor(local, suite, p.curpTutor.trim().toUpperCase(Locale.ROOT), nombreTutor, telefono, correo);

                String matricula = leerTexto(local, "SELECT matricula FROM paciente_matricula WHERE curp = ?", curpNorm);
                if (matricula == null || matricula.isBlank()) {
                    // Si la "CURP" ya es una matrícula (alumno que vino del portal), se usa tal cual.
                    matricula = curpNorm.matches("[A-Z0-9]{6,12}") ? curpNorm : nuevaMatricula(suite);
                }
                matricula = matricula.toUpperCase(Locale.ROOT);
                if (!matricula.matches("[A-Z0-9]{6,12}"))
                    return recordar(Resultado.mal("La matrícula \"" + matricula + "\" no es válida: deben ser de 6 a 12 letras mayúsculas o números."));

                guardarAlumno(suite, matricula, nombre, nacimiento, grado, tutorId);
                suite.commit();
                guardarEnlace(local, "INSERT INTO paciente_matricula(curp, matricula) VALUES(?, ?) "
                        + "ON CONFLICT(curp) DO UPDATE SET matricula = excluded.matricula", curpNorm, matricula);
                return recordar(Resultado.bien("✓ Guardado también en el portal (matrícula " + matricula + ")."));
            } catch (SQLException e) {
                suite.rollback();
                throw e;
            }
        } catch (SQLException e) {
            return recordar(Resultado.mal("Se guardó en este equipo, pero NO en el portal: " + BaseDatosSuite.explicar(e)));
        }
    }

    /** Busca o crea al tutor en el portal y devuelve su id. */
    private static int guardarTutor(Connection local, Connection suite, String curpTutor, String[] nombre,
                                    String telefono, String correo) throws SQLException {
        String enlazado = leerTexto(local, "SELECT tutor_id FROM tutor_portal WHERE curp_tutor = ?", curpTutor);
        Integer id = enlazado == null ? null : Integer.valueOf(enlazado);

        // ¿Existe ese id todavía en el portal? (pudo borrarse en la web)
        if (id != null) {
            try (PreparedStatement p = suite.prepareStatement("SELECT 1 FROM tutores WHERE id = ?")) {
                p.setInt(1, id);
                try (ResultSet r = p.executeQuery()) { if (!r.next()) id = null; }
            }
        }
        // Sin enlace: se busca por teléfono en el mismo plantel para no duplicar al tutor.
        if (id == null) {
            try (PreparedStatement p = suite.prepareStatement(
                    "SELECT id FROM tutores WHERE telefono = ? AND plantel_id = ? ORDER BY id LIMIT 1")) {
                p.setString(1, telefono);
                p.setInt(2, AppConfig.PLANTEL_ID_SUITE);
                try (ResultSet r = p.executeQuery()) { if (r.next()) id = r.getInt(1); }
            }
        }

        if (id == null) {
            // SUPOSICIÓN: el escritorio no captura el parentesco; se guarda "Tutor" y se puede corregir en la web.
            try (PreparedStatement p = suite.prepareStatement(
                    "INSERT INTO tutores (nombre, apellidos, telefono, correo, parentesco, plantel_id) "
                            + "VALUES (?, ?, ?, ?, 'Tutor', ?) RETURNING id")) {
                p.setString(1, nombre[0]);
                p.setString(2, nombre[1]);
                p.setString(3, telefono);
                p.setString(4, correo);
                p.setInt(5, AppConfig.PLANTEL_ID_SUITE);
                try (ResultSet r = p.executeQuery()) { r.next(); id = r.getInt(1); }
            }
        } else {
            String[] separado = respetarSeparacion(suite, "tutores", id, nombre);
            try (PreparedStatement p = suite.prepareStatement(
                    "UPDATE tutores SET nombre = ?, apellidos = ?, telefono = ?, correo = COALESCE(?, correo) WHERE id = ?")) {
                p.setString(1, separado[0]);
                p.setString(2, separado[1]);
                p.setString(3, telefono);
                p.setString(4, correo);
                p.setInt(5, id);
                p.executeUpdate();
            }
        }
        guardarEnlace(local, "INSERT INTO tutor_portal(curp_tutor, tutor_id) VALUES(?, ?) "
                + "ON CONFLICT(curp_tutor) DO UPDATE SET tutor_id = excluded.tutor_id", curpTutor, id);
        return id;
    }

    /** Crea o actualiza al alumno, buscándolo por matrícula dentro del plantel. */
    private static void guardarAlumno(Connection suite, String matricula, String[] nombre, LocalDate nacimiento,
                                      Grado grado, int tutorId) throws SQLException {
        Integer id = null;
        try (PreparedStatement p = suite.prepareStatement("SELECT id FROM alumnos WHERE plantel_id = ? AND matricula = ?")) {
            p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
            p.setString(2, matricula);
            try (ResultSet r = p.executeQuery()) { if (r.next()) id = r.getInt(1); }
        }
        if (id == null) {
            try (PreparedStatement p = suite.prepareStatement(
                    "INSERT INTO alumnos (matricula, nombre, apellidos, fecha_nacimiento, nivel, grado, grupo, usa_lentes, "
                            + "tutor_id, plantel_id, egresado) VALUES (?, ?, ?, ?, ?, ?, ?, false, ?, ?, false)")) {
                p.setString(1, matricula);
                p.setString(2, nombre[0]);
                p.setString(3, nombre[1]);
                p.setDate(4, Date.valueOf(nacimiento));
                p.setString(5, grado.nivel());
                p.setInt(6, grado.grado());
                p.setString(7, grado.letra());
                p.setInt(8, tutorId);
                p.setInt(9, AppConfig.PLANTEL_ID_SUITE);
                p.executeUpdate();
            }
            return;
        }
        String[] separado = respetarSeparacion(suite, "alumnos", id, nombre);
        // Si el alumno está inscrito en un grupo del portal, nivel/grado/grupo los manda el grupo: no se tocan.
        try (PreparedStatement p = suite.prepareStatement(
                "UPDATE alumnos SET nombre = ?, apellidos = ?, fecha_nacimiento = ?, tutor_id = ?, "
                        + "nivel = CASE WHEN grupo_escolar_id IS NULL THEN ? ELSE nivel END, "
                        + "grado = CASE WHEN grupo_escolar_id IS NULL THEN ? ELSE grado END, "
                        + "grupo = CASE WHEN grupo_escolar_id IS NULL THEN ? ELSE grupo END WHERE id = ?")) {
            p.setString(1, separado[0]);
            p.setString(2, separado[1]);
            p.setDate(3, Date.valueOf(nacimiento));
            p.setInt(4, tutorId);
            p.setString(5, grado.nivel());
            p.setInt(6, grado.grado());
            p.setString(7, grado.letra());
            p.setInt(8, id);
            p.executeUpdate();
        }
    }

    /**
     * Si el nombre completo no cambió, se conserva cómo lo separó el portal. Así "Ana | de la Cruz Soto"
     * no se convierte en "Ana de la | Cruz Soto" solo por haber pasado por el escritorio.
     */
    private static String[] respetarSeparacion(Connection suite, String tabla, int id, String[] propuesto) throws SQLException {
        try (PreparedStatement p = suite.prepareStatement("SELECT nombre, apellidos FROM " + tabla + " WHERE id = ?")) {
            p.setInt(1, id);
            try (ResultSet r = p.executeQuery()) {
                if (r.next()) {
                    String actual = (r.getString(1) + " " + r.getString(2)).trim();
                    if (actual.equalsIgnoreCase((propuesto[0] + " " + propuesto[1]).trim()))
                        return new String[]{r.getString(1), r.getString(2)};
                }
            }
        }
        return propuesto;
    }

    /** Actualiza en el portal a un tutor que ya está enlazado (al editarlo desde el escritorio). */
    public static Resultado subirTutor(String curpTutor) {
        if (!activa() || curpTutor == null || curpTutor.isBlank()) return recordar(Resultado.bien(""));
        String curp = curpTutor.trim().toUpperCase(Locale.ROOT);
        try (Connection local = GestorBaseDatos.abrirConexion()) {
            asegurarTablas(local);
            if (leerTexto(local, "SELECT tutor_id FROM tutor_portal WHERE curp_tutor = ?", curp) == null)
                return recordar(Resultado.bien("")); // aún no está en el portal: se sube junto con su alumno
            String curpAlumno = leerTexto(local, "SELECT curp FROM paciente WHERE curp_tutor = ? LIMIT 1", curp);
            // Subir a uno de sus alumnos sube también al tutor, con todas las validaciones.
            return curpAlumno == null ? recordar(Resultado.bien("")) : subirPaciente(curpAlumno);
        } catch (SQLException e) {
            return recordar(Resultado.mal("No se pudo actualizar al tutor en el portal: " + BaseDatosSuite.explicar(e)));
        }
    }

    // =========================================================================
    // BORRAR
    // =========================================================================

    /**
     * Borra al alumno del portal ANTES de borrarlo del escritorio. Si en el portal ya tiene tamizajes o
     * casos, NO se borra (Enfermería perdería su seguimiento) y se avisa.
     */
    public static Resultado eliminarAlumno(String curp) {
        if (!activa()) return recordar(Resultado.bien(""));
        String curpNorm = curp.trim().toUpperCase(Locale.ROOT);
        try (Connection local = GestorBaseDatos.abrirConexion();
             Connection suite = BaseDatosSuite.abrirConexion()) {
            asegurarTablas(local);
            String matricula = leerTexto(local, "SELECT matricula FROM paciente_matricula WHERE curp = ?", curpNorm);
            if (matricula == null) return recordar(Resultado.bien("")); // nunca estuvo en el portal
            Integer id = null;
            int historial = 0;
            try (PreparedStatement p = suite.prepareStatement(
                    "SELECT a.id, (SELECT count(*) FROM tamizajes t WHERE t.alumno_id = a.id) "
                            + "+ (SELECT count(*) FROM casos c WHERE c.alumno_id = a.id) "
                            + "FROM alumnos a WHERE a.plantel_id = ? AND a.matricula = ?")) {
                p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
                p.setString(2, matricula);
                try (ResultSet r = p.executeQuery()) { if (r.next()) { id = r.getInt(1); historial = r.getInt(2); } }
            }
            if (id == null) return recordar(Resultado.bien(""));
            if (historial > 0)
                return recordar(Resultado.mal("No se puede eliminar: en el portal tiene " + historial
                        + " tamizaje(s) o caso(s) de seguimiento. Si ya no estudia aquí, márquelo como egresado en la web."));
            try (PreparedStatement p = suite.prepareStatement("DELETE FROM alumnos WHERE id = ?")) {
                p.setInt(1, id);
                p.executeUpdate();
            }
            return recordar(Resultado.bien("Eliminado también del portal."));
        } catch (SQLException e) {
            return recordar(Resultado.mal("No se pudo eliminar del portal: " + BaseDatosSuite.explicar(e)));
        }
    }

    /** Borra al tutor del portal si ya no tiene alumnos allá. */
    public static Resultado eliminarTutor(String curpTutor) {
        if (!activa()) return recordar(Resultado.bien(""));
        String curp = curpTutor.trim().toUpperCase(Locale.ROOT);
        try (Connection local = GestorBaseDatos.abrirConexion();
             Connection suite = BaseDatosSuite.abrirConexion()) {
            asegurarTablas(local);
            String id = leerTexto(local, "SELECT tutor_id FROM tutor_portal WHERE curp_tutor = ?", curp);
            if (id == null) return recordar(Resultado.bien(""));
            try (PreparedStatement p = suite.prepareStatement("SELECT count(*) FROM alumnos WHERE tutor_id = ?")) {
                p.setInt(1, Integer.parseInt(id));
                try (ResultSet r = p.executeQuery()) {
                    r.next();
                    if (r.getInt(1) > 0) return recordar(Resultado.mal("No se puede eliminar: en el portal todavía tiene alumnos."));
                }
            }
            try (PreparedStatement p = suite.prepareStatement("DELETE FROM tutores WHERE id = ?")) {
                p.setInt(1, Integer.parseInt(id));
                p.executeUpdate();
            } catch (SQLException e) {
                // Por ejemplo: tiene una cuenta de la app ligada. Se deja en el portal.
                return recordar(Resultado.mal("No se pudo eliminar del portal (tiene datos ligados, como su cuenta de la app)."));
            }
            try (PreparedStatement p = local.prepareStatement("DELETE FROM tutor_portal WHERE curp_tutor = ?")) {
                p.setString(1, curp);
                p.executeUpdate();
            }
            return recordar(Resultado.bien("Eliminado también del portal."));
        } catch (SQLException e) {
            return recordar(Resultado.mal("No se pudo eliminar del portal: " + BaseDatosSuite.explicar(e)));
        }
    }

    // =========================================================================
    // BAJAR: portal → escritorio
    // =========================================================================

    /** Arranca la descarga automática: al iniciar y cada 2 minutos, en segundo plano. */
    public static synchronized void iniciarDescargaAutomatica() {
        if (programador != null) return;
        programador = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "descarga-portal");
            t.setDaemon(true);
            return t;
        });
        programador.scheduleWithFixedDelay(() -> {
            try { if (activa()) descargar(); } catch (Throwable t) { System.err.println("[SUITE] " + t.getMessage()); }
        }, 3, 120, TimeUnit.SECONDS);
    }

    /**
     * Copia a SQLite los alumnos (y sus tutores) que el portal tiene en el plantel de este equipo.
     * No borra nada local. Devuelve cuántos alumnos se copiaron, o -1 si falló.
     */
    public static synchronized int descargar() {
        if (!activa()) return 0;
        int copiados = 0;
        String sql = "SELECT a.matricula, a.nombre, a.apellidos, a.fecha_nacimiento, a.nivel, a.grado, a.grupo, "
                + "t.id, t.nombre, t.apellidos, t.telefono, t.correo, a.grupo_escolar_id "
                + "FROM alumnos a JOIN tutores t ON t.id = a.tutor_id WHERE a.plantel_id = ? AND NOT a.egresado";
        try (Connection suite = BaseDatosSuite.abrirConexion();
             Connection local = GestorBaseDatos.abrirConexion();
             PreparedStatement p = suite.prepareStatement(sql)) {
            asegurarTablas(local);
            p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
            local.setAutoCommit(false);
            // Fase 3: primero los grupos, para poder inscribir a cada alumno en el suyo.
            GruposSuite.descargar(suite, local);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    String matricula = r.getString(1);
                    // ¿Este alumno ya tiene CURP en el escritorio? Si no, su matrícula hace de CURP.
                    String curp = leerTexto(local, "SELECT curp FROM paciente_matricula WHERE matricula = ?", matricula);
                    if (curp == null) curp = matricula;

                    int tutorId = r.getInt(8);
                    String curpTutor = leerTexto(local, "SELECT curp_tutor FROM tutor_portal WHERE tutor_id = ?", String.valueOf(tutorId));
                    if (curpTutor == null) curpTutor = "PT-" + tutorId;

                    try (PreparedStatement t = local.prepareStatement(
                            "INSERT INTO tutor (curp, nombre, telefono, correo) VALUES (?, ?, ?, ?) "
                                    + "ON CONFLICT(curp) DO UPDATE SET nombre=excluded.nombre, telefono=excluded.telefono, correo=excluded.correo")) {
                        t.setString(1, curpTutor);
                        t.setString(2, (r.getString(9) + " " + r.getString(10)).trim());
                        t.setString(3, r.getString(11));
                        t.setString(4, r.getString(12) == null ? "" : r.getString(12));
                        t.executeUpdate();
                    }
                    // El portal manda: grado y grupo escolar quedan como están allá (fase 3).
                    int grupoPortal = r.getInt(13);
                    Integer idGrupoLocal = r.wasNull() ? null : GruposSuite.grupoLocal(local, grupoPortal);
                    try (PreparedStatement a = local.prepareStatement(
                            "INSERT INTO paciente (curp, nombre, fecha_nacimiento, grado_grupo, curp_tutor, id_grupo, egresado) VALUES (?, ?, ?, ?, ?, ?, 0) "
                                    + "ON CONFLICT(curp) DO UPDATE SET nombre=excluded.nombre, fecha_nacimiento=excluded.fecha_nacimiento, "
                                    + "grado_grupo=excluded.grado_grupo, curp_tutor=excluded.curp_tutor, id_grupo=excluded.id_grupo, egresado=0")) {
                        a.setString(1, curp);
                        a.setString(2, (r.getString(2) + " " + r.getString(3)).trim());
                        a.setString(3, r.getDate(4) == null ? "" : r.getDate(4).toLocalDate().toString());
                        a.setString(4, GestorGrupos.etiqueta(r.getString(5), r.getInt(6), r.getString(7)));
                        a.setString(5, curpTutor);
                        if (idGrupoLocal == null) a.setNull(6, java.sql.Types.INTEGER); else a.setInt(6, idGrupoLocal);
                        a.executeUpdate();
                    }
                    guardarEnlace(local, "INSERT INTO paciente_matricula(curp, matricula) VALUES(?, ?) "
                            + "ON CONFLICT(curp) DO UPDATE SET matricula = excluded.matricula", curp, matricula);
                    guardarEnlace(local, "INSERT INTO tutor_portal(curp_tutor, tutor_id) VALUES(?, ?) "
                            + "ON CONFLICT(curp_tutor) DO UPDATE SET tutor_id = excluded.tutor_id", curpTutor, tutorId);
                    copiados++;
                }
                local.commit();
            } catch (SQLException e) {
                local.rollback();
                throw e;
            }
            ultimoMensaje = "Alumnos actualizados desde el portal: " + copiados + ".";
            return copiados;
        } catch (SQLException e) {
            ultimoMensaje = "No se pudieron traer los alumnos del portal: " + BaseDatosSuite.explicar(e);
            System.err.println("[SUITE] " + ultimoMensaje);
            return -1;
        }
    }

    // =========================================================================
    // Traducciones (públicas para poder probarlas)
    // =========================================================================

    /** Nivel, grado y letra del grupo, como los guarda el portal. */
    public record Grado(String nivel, int grado, String letra) { }

    private static final Pattern GRADO = Pattern.compile("([1-6])");
    private static final Pattern LETRA = Pattern.compile("(?:^|[^A-Za-zÁÉÍÓÚáéíóú])([A-Fa-f])(?:$|[^A-Za-zÁÉÍÓÚáéíóú])");

    /**
     * Interpreta textos como "3° B - Primaria", "3 · B", "2B secundaria" o "1° A".
     * SUPOSICIÓN: si no dice el nivel, se toma Primaria (en secundaria el grado no puede pasar de 3).
     * Devuelve null si no se encuentra grado o grupo, o si la combinación no es válida.
     */
    public static Grado interpretarGrado(String texto) {
        if (texto == null || texto.isBlank()) return null;
        String t = texto.trim();
        String minus = t.toLowerCase(Locale.ROOT);
        String nivel = minus.contains("sec") ? "Secundaria" : "Primaria";
        // Se quita la palabra del nivel para que sus letras (la "a" de Primaria) no se confundan con el grupo.
        String sinNivel = t.replaceAll("(?i)primaria|secundaria|prim\\.?|sec\\.?", " ");
        Matcher g = GRADO.matcher(sinNivel);
        Matcher l = LETRA.matcher(sinNivel.replaceAll("[0-9°º]", " "));
        if (!g.find() || !l.find()) return null;
        int grado = Integer.parseInt(g.group(1));
        if (nivel.equals("Secundaria") && grado > 3) return null;
        return new Grado(nivel, grado, l.group(1).toUpperCase(Locale.ROOT));
    }

    /**
     * Separa "Nombre(s) Apellido1 Apellido2" en {nombre, apellidos}.
     * SUPOSICIÓN: las dos últimas palabras son los apellidos (con 2 palabras, la última). Los apellidos
     * compuestos ("de la Cruz") se separan mal la primera vez; se pueden corregir en la web y el
     * escritorio ya no los vuelve a separar (ver respetarSeparacion).
     */
    public static String[] separarNombre(String completo) {
        if (completo == null) return null;
        String[] palabras = completo.trim().split("\\s+");
        if (palabras.length < 2) return null;
        int corte = palabras.length == 2 ? 1 : palabras.length - 2;
        String nombre = String.join(" ", Arrays.copyOfRange(palabras, 0, corte));
        String apellidos = String.join(" ", Arrays.copyOfRange(palabras, corte, palabras.length));
        if (nombre.length() < 2 || apellidos.length() < 2) return null;
        return new String[]{nombre, apellidos};
    }

    /** Fecha capturada (aaaa-mm-dd) o, si no hay, la que viene dentro de la CURP (posiciones 5 a 10: AAMMDD). */
    public static LocalDate fechaNacimiento(String capturada, String curp) {
        if (capturada != null && !capturada.isBlank()) {
            try { return LocalDate.parse(capturada.trim()); } catch (DateTimeParseException ignored) { }
        }
        if (curp == null || !curp.matches("[A-Z][AEIOUX][A-Z]{2}\\d{6}[HMX][A-Z]{5}[A-Z0-9]\\d")) return null;
        try {
            int aa = Integer.parseInt(curp.substring(4, 6));
            int mm = Integer.parseInt(curp.substring(6, 8));
            int dd = Integer.parseInt(curp.substring(8, 10));
            // En la CURP, el carácter 17 es número para nacidos antes del 2000 y letra desde el 2000.
            int siglo = Character.isDigit(curp.charAt(16)) ? 1900 : 2000;
            return LocalDate.of(siglo + aa, mm, dd);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * SUPOSICIÓN: si el alumno no tiene matrícula de la escuela, se le crea una provisional "ES" + 8
     * letras/números (cumple el formato del portal). Se puede cambiar después en la web.
     */
    private static String nuevaMatricula(Connection suite) throws SQLException {
        final String alfabeto = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // sin 0/O ni 1/I para no confundir
        for (int intento = 0; intento < 20; intento++) {
            StringBuilder sb = new StringBuilder("ES");
            for (int i = 0; i < 8; i++) sb.append(alfabeto.charAt(ALEATORIO.nextInt(alfabeto.length())));
            try (PreparedStatement p = suite.prepareStatement("SELECT 1 FROM alumnos WHERE plantel_id = ? AND matricula = ?")) {
                p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
                p.setString(2, sb.toString());
                try (ResultSet r = p.executeQuery()) { if (!r.next()) return sb.toString(); }
            }
        }
        throw new SQLException("No se pudo generar una matrícula libre.");
    }

    private static Resultado recordar(Resultado r) {
        if (!r.mensaje().isBlank()) ultimoMensaje = r.mensaje();
        if (!r.ok()) System.err.println("[SUITE] " + r.mensaje());
        return r;
    }
}
