package com.eyesofter.db;

import com.eyesofter.config.AppConfig;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * FASE 3 de la conexión directa: grupos escolares en la tabla {@code grupos} del portal.
 *
 * <p>Mismo patrón que {@link AlumnosSuite}: el escritorio trabaja con su tabla local {@code grupo}
 * y esta clase refleja cada cambio en Postgres (subir) y trae los grupos del portal (bajar).
 * La tabla local {@code grupo_portal} une el id del grupo en el escritorio con su id en el portal.</p>
 *
 * <h2>Qué se refleja en el portal</h2>
 * <ul>
 *   <li>Crear, editar y eliminar un grupo.</li>
 *   <li>Inscribir o quitar alumnos: cambia {@code alumnos.grupo_escolar_id} y, como en la web, el
 *       nivel, grado y letra del alumno pasan a ser los del grupo.</li>
 *   <li>Pasar de año: el grupo sube de grado (y de ciclo); en el último grado se cierra
 *       ({@code activo = false}) y sus alumnos quedan como egresados.</li>
 * </ul>
 *
 * <h2>Lo que se queda solo en el escritorio</h2>
 * El portal solo tiene Primaria y Secundaria, y grupos de la A a la F. Un grupo de Preescolar o
 * con otra letra se guarda únicamente en este equipo y se avisa.
 */
public final class GruposSuite {

    private GruposSuite() { }

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /** Último problema al escribir en el portal (null = todo bien). La pantalla de Grupos lo muestra y lo limpia. */
    private static volatile String ultimoError;

    /** Devuelve el último error y lo borra, para mostrarlo una sola vez. */
    public static String tomarError() {
        String e = ultimoError;
        ultimoError = null;
        return e;
    }

    static void asegurarTablas(Connection local) throws SQLException {
        try (Statement s = local.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS grupo_portal (id_grupo INTEGER PRIMARY KEY, grupo_id INTEGER NOT NULL)");
        }
    }

    /** ¿Este grupo se puede guardar en el portal? (null = sí; si no, el motivo). */
    static String motivoSoloLocal(String nivel, String letra) {
        if (!"Primaria".equalsIgnoreCase(nivel) && !"Secundaria".equalsIgnoreCase(nivel))
            return "El portal no maneja " + nivel + ": el grupo se guardó solo en este equipo.";
        if (letra == null || !letra.trim().toUpperCase(Locale.ROOT).matches("[A-F]"))
            return "El portal solo acepta grupos de la A a la F: el grupo se guardó solo en este equipo.";
        return null;
    }

    /** "primaria" → "Primaria" (así lo guarda el portal). */
    static String nivelPortal(String nivel) {
        return "secundaria".equalsIgnoreCase(nivel) ? "Secundaria" : "Primaria";
    }

    // =========================================================================
    // SUBIR: escritorio → portal
    // =========================================================================

    /**
     * Refleja en el portal el estado actual de estos grupos locales y de sus alumnos, en el orden dado
     * (al pasar de año a todos se sube del grado más alto al más bajo, para que el 6° A egrese antes de
     * que el 5° A ocupe su lugar; el portal tampoco permite dos "6° A" activos). Todo en una transacción.
     */
    public static void subirGrupos(List<Integer> idsLocales) {
        if (!AlumnosSuite.activa() || idsLocales == null || idsLocales.isEmpty()) return;
        List<String> avisos = new ArrayList<>();
        try (Connection local = GestorBaseDatos.abrirConexion();
             Connection suite = BaseDatosSuite.abrirConexion()) {
            asegurarTablas(local);
            AlumnosSuite.asegurarTablas(local);
            suite.setAutoCommit(false);
            try {
                List<int[]> enlaces = new ArrayList<>();
                for (int idLocal : idsLocales) {
                    Integer idPortal = subirUno(local, suite, idLocal, avisos);
                    if (idPortal != null) enlaces.add(new int[]{idLocal, idPortal});
                }
                suite.commit();
                for (int[] e : enlaces) guardarEnlace(local, e[0], e[1]);
            } catch (SQLException e) {
                suite.rollback();
                throw e;
            }
        } catch (SQLException e) {
            avisos.add("El cambio se guardó en este equipo, pero NO en el portal: " + BaseDatosSuite.explicar(e));
        }
        ultimoError = avisos.isEmpty() ? null : String.join("\n", avisos);
        if (ultimoError != null) System.err.println("[SUITE] " + ultimoError);
    }

    /** Sube un grupo y la inscripción de sus alumnos. Devuelve el id en el portal (null si se queda local). */
    private static Integer subirUno(Connection local, Connection suite, int idLocal, List<String> avisos) throws SQLException {
        GestorGrupos.GrupoInfo g = GestorGrupos.buscar(idLocal);
        if (g == null) return null;
        String soloLocal = motivoSoloLocal(g.nivel(), g.letra());
        if (soloLocal != null) { avisos.add(g.etiqueta() + ": " + soloLocal); return null; }

        String nivel = nivelPortal(g.nivel());
        String letra = g.letra().trim().toUpperCase(Locale.ROOT);
        Integer idPortal = enlace(local, idLocal);
        if (idPortal != null && !existeEnPortal(suite, idPortal)) idPortal = null; // lo borraron en la web
        if (idPortal == null && g.activo()) {
            // Sin enlace: si en el portal ya hay ese mismo grupo activo, es el mismo grupo.
            try (PreparedStatement p = suite.prepareStatement(
                    "SELECT id FROM grupos WHERE plantel_id = ? AND activo AND nivel = ? AND grado = ? AND letra = ?")) {
                p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
                p.setString(2, nivel);
                p.setInt(3, g.grado());
                p.setString(4, letra);
                try (ResultSet r = p.executeQuery()) { if (r.next()) idPortal = r.getInt(1); }
            }
        }

        if (idPortal == null) {
            try (PreparedStatement p = suite.prepareStatement(
                    "INSERT INTO grupos (plantel_id, nivel, grado, letra, ciclo_escolar, docente, activo, promovido_en) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")) {
                llenarGrupo(p, 1, g, nivel, letra);
                try (ResultSet r = p.executeQuery()) { r.next(); idPortal = r.getInt(1); }
            }
        } else {
            try (PreparedStatement p = suite.prepareStatement(
                    "UPDATE grupos SET plantel_id = ?, nivel = ?, grado = ?, letra = ?, ciclo_escolar = ?, docente = ?, "
                            + "activo = ?, promovido_en = ? WHERE id = ?")) {
                llenarGrupo(p, 1, g, nivel, letra);
                p.setInt(9, idPortal);
                p.executeUpdate();
            }
        }

        // Alumnos inscritos en el escritorio → apuntan a este grupo en el portal.
        // Activo: toman nivel, grado y letra del grupo (igual que GruposEscolares.Sincronizar en la web).
        // Egresado: conservan su último grado y quedan marcados como egresados.
        try (PreparedStatement lista = local.prepareStatement(
                "SELECT m.matricula, COALESCE(p.egresado, 0) FROM paciente p JOIN paciente_matricula m ON m.curp = p.curp WHERE p.id_grupo = ?");
             PreparedStatement act = suite.prepareStatement(
                     "UPDATE alumnos SET grupo_escolar_id = ?, egresado = ?, "
                             + "nivel = CASE WHEN ? THEN nivel ELSE ? END, grado = CASE WHEN ? THEN grado ELSE ? END, "
                             + "grupo = CASE WHEN ? THEN grupo ELSE ? END WHERE plantel_id = ? AND matricula = ?")) {
            lista.setInt(1, idLocal);
            try (ResultSet r = lista.executeQuery()) {
                while (r.next()) {
                    boolean egresado = !g.activo() || r.getInt(2) == 1;
                    act.setInt(1, idPortal);
                    act.setBoolean(2, egresado);
                    act.setBoolean(3, egresado);
                    act.setString(4, nivel);
                    act.setBoolean(5, egresado);
                    act.setInt(6, g.grado());
                    act.setBoolean(7, egresado);
                    act.setString(8, letra);
                    act.setInt(9, AppConfig.PLANTEL_ID_SUITE);
                    act.setString(10, r.getString(1));
                    act.addBatch();
                }
            }
            act.executeBatch();
        }

        // Alumnos que el escritorio ya sacó de este grupo, pero que en el portal siguen en él.
        // Solo se tocan alumnos que el escritorio conoce (tienen matrícula enlazada).
        List<String> fuera = new ArrayList<>();
        try (PreparedStatement p = suite.prepareStatement("SELECT matricula FROM alumnos WHERE grupo_escolar_id = ? AND NOT egresado")) {
            p.setInt(1, idPortal);
            try (ResultSet r = p.executeQuery()) { while (r.next()) fuera.add(r.getString(1)); }
        }
        for (String matricula : fuera) {
            try (PreparedStatement p = local.prepareStatement(
                    "SELECT p.id_grupo FROM paciente_matricula m JOIN paciente p ON p.curp = m.curp WHERE m.matricula = ?")) {
                p.setString(1, matricula);
                try (ResultSet r = p.executeQuery()) {
                    if (!r.next()) continue;                       // el escritorio no lo conoce: no se toca
                    int idGrupoLocal = r.getInt(1);
                    if (!r.wasNull() && idGrupoLocal == idLocal) continue; // sigue en el grupo
                }
            }
            quitarEnPortal(suite, matricula);
        }
        return idPortal;
    }

    private static void llenarGrupo(PreparedStatement p, int desde, GestorGrupos.GrupoInfo g, String nivel, String letra) throws SQLException {
        p.setInt(desde, AppConfig.PLANTEL_ID_SUITE);
        p.setString(desde + 1, nivel);
        p.setInt(desde + 2, g.grado());
        p.setString(desde + 3, letra);
        p.setString(desde + 4, g.cicloEscolar());
        if (g.docente() == null || g.docente().isBlank()) p.setNull(desde + 5, Types.VARCHAR);
        else p.setString(desde + 5, g.docente());
        p.setBoolean(desde + 6, g.activo());
        OffsetDateTime promovido = aPortal(g.promovidoEn());
        if (promovido == null) p.setNull(desde + 7, Types.TIMESTAMP_WITH_TIMEZONE);
        else p.setObject(desde + 7, promovido);
    }

    /** Borra el grupo en el portal ANTES de borrarlo aquí. Sus alumnos quedan sin grupo (como en la web). */
    public static boolean eliminarGrupo(int idLocal) {
        if (!AlumnosSuite.activa()) return true;
        try (Connection local = GestorBaseDatos.abrirConexion();
             Connection suite = BaseDatosSuite.abrirConexion()) {
            asegurarTablas(local);
            Integer idPortal = enlace(local, idLocal);
            if (idPortal == null) return true;
            // Primero se desinscriben (por si la llave foránea no tuviera ON DELETE SET NULL).
            try (PreparedStatement p = suite.prepareStatement("UPDATE alumnos SET grupo_escolar_id = NULL WHERE grupo_escolar_id = ?")) {
                p.setInt(1, idPortal);
                p.executeUpdate();
            }
            try (PreparedStatement p = suite.prepareStatement("DELETE FROM grupos WHERE id = ?")) {
                p.setInt(1, idPortal);
                p.executeUpdate();
            }
            try (PreparedStatement p = local.prepareStatement("DELETE FROM grupo_portal WHERE id_grupo = ?")) {
                p.setInt(1, idLocal);
                p.executeUpdate();
            }
            return true;
        } catch (SQLException e) {
            ultimoError = "No se eliminó el grupo porque el portal no respondió: " + BaseDatosSuite.explicar(e);
            return false;
        }
    }

    /** Saca al alumno de su grupo en el portal (conserva su grado). */
    public static void quitarAlumno(String curp) {
        if (!AlumnosSuite.activa() || curp == null) return;
        try (Connection local = GestorBaseDatos.abrirConexion();
             Connection suite = BaseDatosSuite.abrirConexion();
             PreparedStatement p = local.prepareStatement("SELECT matricula FROM paciente_matricula WHERE curp = ?")) {
            p.setString(1, curp.trim().toUpperCase(Locale.ROOT));
            try (ResultSet r = p.executeQuery()) { if (r.next()) quitarEnPortal(suite, r.getString(1)); }
        } catch (SQLException e) {
            ultimoError = "Se quitó del grupo en este equipo, pero NO en el portal: " + BaseDatosSuite.explicar(e);
        }
    }

    private static void quitarEnPortal(Connection suite, String matricula) throws SQLException {
        try (PreparedStatement p = suite.prepareStatement("UPDATE alumnos SET grupo_escolar_id = NULL WHERE plantel_id = ? AND matricula = ?")) {
            p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
            p.setString(2, matricula);
            p.executeUpdate();
        }
    }

    // =========================================================================
    // BAJAR: portal → escritorio (lo llama AlumnosSuite.descargar, antes de los alumnos)
    // =========================================================================

    /** Copia los grupos del plantel a la tabla local {@code grupo}. El portal manda. */
    static void descargar(Connection suite, Connection local) throws SQLException {
        asegurarTablas(local);
        try (PreparedStatement p = suite.prepareStatement(
                "SELECT id, nivel, grado, letra, ciclo_escolar, docente, activo, promovido_en FROM grupos WHERE plantel_id = ?")) {
            p.setInt(1, AppConfig.PLANTEL_ID_SUITE);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    int idPortal = r.getInt(1);
                    String nivel = r.getString(2);
                    int grado = r.getInt(3);
                    String letra = r.getString(4);
                    boolean activo = r.getBoolean(7);
                    String promovido = aLocal(r.getObject(8, OffsetDateTime.class));

                    Integer idLocal = enlaceInverso(local, idPortal);
                    if (idLocal == null && activo) idLocal = activoLocalSinEnlace(local, nivel, grado, letra);
                    if (idLocal == null) {
                        try (PreparedStatement i = local.prepareStatement(
                                "INSERT INTO grupo (nivel, grado, letra, ciclo_escolar, docente, activo, promovido_en) VALUES (?, ?, ?, ?, ?, ?, ?)",
                                Statement.RETURN_GENERATED_KEYS)) {
                            i.setString(1, nivel);
                            i.setInt(2, grado);
                            i.setString(3, letra);
                            i.setString(4, r.getString(5));
                            i.setString(5, r.getString(6));
                            i.setInt(6, activo ? 1 : 0);
                            i.setString(7, promovido);
                            i.executeUpdate();
                            try (ResultSet k = i.getGeneratedKeys()) { k.next(); idLocal = k.getInt(1); }
                        } catch (SQLException e) {
                            // Por ejemplo: ya hay un grupo local activo igual pero enlazado a otro grupo del portal.
                            System.err.println("[SUITE] No se pudo traer el grupo " + grado + "° " + letra + ": " + e.getMessage());
                            continue;
                        }
                    } else {
                        try (PreparedStatement u = local.prepareStatement(
                                "UPDATE grupo SET nivel = ?, grado = ?, letra = ?, ciclo_escolar = ?, docente = ?, activo = ?, promovido_en = ? WHERE id_grupo = ?")) {
                            u.setString(1, nivel);
                            u.setInt(2, grado);
                            u.setString(3, letra);
                            u.setString(4, r.getString(5));
                            u.setString(5, r.getString(6));
                            u.setInt(6, activo ? 1 : 0);
                            u.setString(7, promovido);
                            u.setInt(8, idLocal);
                            u.executeUpdate();
                        } catch (SQLException e) {
                            System.err.println("[SUITE] No se pudo actualizar el grupo " + grado + "° " + letra + ": " + e.getMessage());
                            continue;
                        }
                    }
                    guardarEnlace(local, idLocal, idPortal);
                }
            }
        }
    }

    /** Id del grupo local que corresponde a un grupo del portal (null si no se conoce). */
    static Integer grupoLocal(Connection local, Integer idPortal) throws SQLException {
        return idPortal == null ? null : enlaceInverso(local, idPortal);
    }

    // =========================================================================
    // Auxiliares
    // =========================================================================

    private static Integer enlace(Connection local, int idLocal) throws SQLException {
        try (PreparedStatement p = local.prepareStatement("SELECT grupo_id FROM grupo_portal WHERE id_grupo = ?")) {
            p.setInt(1, idLocal);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getInt(1) : null; }
        }
    }

    private static Integer enlaceInverso(Connection local, int idPortal) throws SQLException {
        try (PreparedStatement p = local.prepareStatement("SELECT id_grupo FROM grupo_portal WHERE grupo_id = ?")) {
            p.setInt(1, idPortal);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getInt(1) : null; }
        }
    }

    private static void guardarEnlace(Connection local, int idLocal, int idPortal) throws SQLException {
        try (PreparedStatement p = local.prepareStatement("DELETE FROM grupo_portal WHERE grupo_id = ? AND id_grupo <> ?")) {
            p.setInt(1, idPortal);
            p.setInt(2, idLocal);
            p.executeUpdate();
        }
        try (PreparedStatement p = local.prepareStatement(
                "INSERT INTO grupo_portal (id_grupo, grupo_id) VALUES (?, ?) ON CONFLICT(id_grupo) DO UPDATE SET grupo_id = excluded.grupo_id")) {
            p.setInt(1, idLocal);
            p.setInt(2, idPortal);
            p.executeUpdate();
        }
    }

    private static Integer activoLocalSinEnlace(Connection local, String nivel, int grado, String letra) throws SQLException {
        try (PreparedStatement p = local.prepareStatement(
                "SELECT g.id_grupo FROM grupo g LEFT JOIN grupo_portal e ON e.id_grupo = g.id_grupo "
                        + "WHERE g.activo = 1 AND e.id_grupo IS NULL AND lower(g.nivel) = lower(?) AND g.grado = ? AND upper(g.letra) = upper(?)")) {
            p.setString(1, nivel);
            p.setInt(2, grado);
            p.setString(3, letra);
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getInt(1) : null; }
        }
    }

    private static boolean existeEnPortal(Connection suite, int idPortal) throws SQLException {
        try (PreparedStatement p = suite.prepareStatement("SELECT 1 FROM grupos WHERE id = ?")) {
            p.setInt(1, idPortal);
            try (ResultSet r = p.executeQuery()) { return r.next(); }
        }
    }

    /** Fecha local del escritorio ("2026-08-20T10:00:00") → fecha con zona horaria para el portal. */
    static OffsetDateTime aPortal(String local) {
        if (local == null || local.isBlank()) return null;
        try {
            return LocalDateTime.parse(local, ISO).atZone(ZoneId.systemDefault()).toOffsetDateTime();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Fecha del portal (UTC) → fecha local del escritorio. */
    static String aLocal(OffsetDateTime portal) {
        return portal == null ? null : portal.atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime().format(ISO);
    }
}
