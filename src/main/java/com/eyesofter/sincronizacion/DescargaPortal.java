package com.eyesofter.sincronizacion;

import com.eyesofter.db.AlumnosSuite;
import com.eyesofter.db.GestorBaseDatos;
import com.eyesofter.db.GestorGrupos;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Trae al escritorio los grupos y alumnos de la escuela <b>por la API</b> del portal, con el
 * token que el equipo obtiene solo al iniciar sesión con una cuenta de Dirección o Enfermería.
 *
 * <p>Así ya no hace falta capturar la dirección ni la contraseña de la base PostgreSQL en cada
 * laptop: con entrar a la app basta para ver lo mismo que en el portal y en la app móvil.</p>
 *
 * <p><b>Cada cuándo:</b> al iniciar, cada {@value #SEGUNDOS_ENTRE_DESCARGAS} segundos, y en cuanto
 * se abre Pacientes o Grupos ({@link #pedirAhora()}). Lo que se captura en el escritorio NO
 * espera a esto: se envía al portal en el momento (ver {@link ColaSincronizacion#despertar()}).</p>
 *
 * <p><b>Cómo:</b> {@code GET /api/escritorio/grupos} da los grupos; por cada uno,
 * {@code GET /api/escritorio/grupo?nivel=&grado=&grupo=} da sus alumnos (con su tutor). Todo se
 * guarda en la base local (SQLite) en una sola transacción. No se borra nada local: un alumno
 * capturado solo aquí sigue apareciendo.</p>
 *
 * <p>Si algo cambió respecto a la descarga anterior, se avisa a las pantallas abiertas
 * ({@link #alCambiar(Runnable)}) para que se actualicen solas.</p>
 *
 * <p>Si la conexión directa a PostgreSQL está configurada ({@link AlumnosSuite#activa()}), esta
 * descarga no corre, para no traer lo mismo dos veces.</p>
 */
public final class DescargaPortal {
    private DescargaPortal() { }

    public static final int SEGUNDOS_ENTRE_DESCARGAS = 15;

    private static ScheduledExecutorService programador;
    private static final List<Runnable> OYENTES = new CopyOnWriteArrayList<>();
    private static volatile int firmaAnterior = 0;
    private static volatile String ultimoMensaje = "";

    /** Lo que pasó en la última descarga (para mostrarlo en Configuración si hace falta). */
    public static String getUltimoMensaje() { return ultimoMensaje; }

    /** Arranca la descarga automática en segundo plano (se llama una vez, al abrir la app). */
    public static synchronized void iniciar() {
        if (programador != null) return;
        programador = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "descarga-portal-api");
            t.setDaemon(true);   // no impide cerrar la app
            return t;
        });
        programador.scheduleWithFixedDelay(DescargaPortal::descargarSeguro, 2, SEGUNDOS_ENTRE_DESCARGAS, TimeUnit.SECONDS);
    }

    /** Pide una descarga inmediata (al iniciar sesión o al abrir Pacientes / Grupos). */
    public static void pedirAhora() {
        ScheduledExecutorService p = programador;
        if (p != null) p.execute(DescargaPortal::descargarSeguro);
    }

    /**
     * Registra una acción que se ejecuta (en el hilo de descarga) cuando llegan datos nuevos.
     * La pantalla debe pasarla a JavaFX con {@code Platform.runLater}. Devuelve cómo quitarla.
     */
    public static Runnable alCambiar(Runnable accion) {
        OYENTES.add(accion);
        return () -> OYENTES.remove(accion);
    }

    private static void descargarSeguro() {
        try { descargar(); } catch (Throwable t) { System.err.println("[PORTAL] " + t.getMessage()); }
    }

    /** Hace una descarga completa. Devuelve cuántos alumnos se guardaron, o -1 si no se pudo. */
    public static synchronized int descargar() {
        if (AlumnosSuite.activa() || !ClienteSuite.estaConfigurado()) return 0;

        // 1. Pedir todo a la API ANTES de tocar la base local (si la red falla, no se cambia nada).
        List<ClienteSuite.GrupoPortal> grupos;
        List<List<ClienteSuite.AlumnoPortal>> alumnosPorGrupo = new ArrayList<>();
        try {
            grupos = ClienteSuite.grupos();
            for (ClienteSuite.GrupoPortal g : grupos) alumnosPorGrupo.add(ClienteSuite.alumnosDelGrupo(g));
        } catch (IllegalStateException e) {
            ultimoMensaje = "No se pudieron traer los alumnos del portal: " + e.getMessage();
            return -1;
        }

        // 2. Si nada cambió desde la última vez, no se toca la base ni se refrescan pantallas.
        int firma = firma(grupos, alumnosPorGrupo);
        if (firma == firmaAnterior) return 0;

        // 3. Guardar en SQLite en una sola transacción.
        int guardados = 0;
        try (Connection local = GestorBaseDatos.abrirConexion()) {
            asegurarTablas(local);
            local.setAutoCommit(false);
            try {
                for (int i = 0; i < grupos.size(); i++) {
                    ClienteSuite.GrupoPortal g = grupos.get(i);
                    Integer idGrupo = grupoLocal(local, g);
                    for (ClienteSuite.AlumnoPortal a : alumnosPorGrupo.get(i)) {
                        guardarAlumno(local, a, g, idGrupo);
                        guardados++;
                    }
                }
                local.commit();
            } catch (SQLException e) {
                local.rollback();
                throw e;
            }
        } catch (SQLException e) {
            ultimoMensaje = "No se pudieron guardar los alumnos del portal en este equipo: " + e.getMessage();
            System.err.println("[PORTAL] " + ultimoMensaje);
            return -1;
        }
        firmaAnterior = firma;
        ultimoMensaje = "Alumnos actualizados desde el portal: " + guardados + " en " + grupos.size() + " grupos.";
        for (Runnable r : OYENTES) {
            try { r.run(); } catch (Exception e) { System.err.println("[PORTAL] " + e.getMessage()); }
        }
        return guardados;
    }

    /** Un número que cambia si cambia cualquier dato descargado (para saber si hay algo nuevo). */
    private static int firma(List<ClienteSuite.GrupoPortal> grupos, List<List<ClienteSuite.AlumnoPortal>> alumnos) {
        return java.util.Objects.hash(grupos, alumnos);   // los record comparan todos sus campos
    }

    private static void asegurarTablas(Connection local) throws SQLException {
        try (Statement s = local.createStatement()) {
            // La misma tabla de enlace CURP ↔ matrícula que usa la cola de envíos.
            s.execute("CREATE TABLE IF NOT EXISTS paciente_matricula (curp TEXT PRIMARY KEY, matricula TEXT NOT NULL)");
        }
    }

    /** Id del grupo local activo igual al del portal; si no existe, lo crea. */
    private static Integer grupoLocal(Connection local, ClienteSuite.GrupoPortal g) throws SQLException {
        try (PreparedStatement p = local.prepareStatement(
                "SELECT id_grupo FROM grupo WHERE activo = 1 AND lower(nivel) = lower(?) AND grado = ? AND upper(letra) = upper(?)")) {
            p.setString(1, g.nivel());
            p.setInt(2, g.grado());
            p.setString(3, g.grupo());
            try (ResultSet r = p.executeQuery()) { if (r.next()) return r.getInt(1); }
        }
        try (PreparedStatement i = local.prepareStatement(
                "INSERT INTO grupo (nivel, grado, letra, ciclo_escolar, activo) VALUES (?, ?, ?, ?, 1)",
                Statement.RETURN_GENERATED_KEYS)) {
            i.setString(1, g.nivel());
            i.setInt(2, g.grado());
            i.setString(3, g.grupo().toUpperCase(Locale.ROOT));
            i.setString(4, GestorGrupos.cicloActual());
            i.executeUpdate();
            try (ResultSet k = i.getGeneratedKeys()) { return k.next() ? k.getInt(1) : null; }
        }
    }

    private static void guardarAlumno(Connection local, ClienteSuite.AlumnoPortal a, ClienteSuite.GrupoPortal g,
                                      Integer idGrupo) throws SQLException {
        // ¿Con qué clave se guarda? La CURP si el portal la tiene; si no, la que ya se usaba aquí
        // para esa matrícula; si no, la matrícula (como hacía la conexión directa).
        String curp = vacioANull(a.curp());
        if (curp == null) curp = leerTexto(local, "SELECT curp FROM paciente_matricula WHERE matricula = ?", a.matricula());
        if (curp == null) curp = a.matricula();
        curp = curp.toUpperCase(Locale.ROOT);

        String curpTutor = tutor(local, curp, a);

        String etiqueta = GestorGrupos.etiqueta(g.nivel(), g.grado(), g.grupo());
        try (PreparedStatement p = local.prepareStatement(
                "INSERT INTO paciente (curp, nombre, fecha_nacimiento, grado_grupo, curp_tutor, id_grupo, egresado) VALUES (?, ?, ?, ?, ?, ?, 0) "
                        + "ON CONFLICT(curp) DO UPDATE SET nombre = excluded.nombre, "
                        + "fecha_nacimiento = CASE WHEN excluded.fecha_nacimiento = '' THEN paciente.fecha_nacimiento ELSE excluded.fecha_nacimiento END, "
                        + "grado_grupo = excluded.grado_grupo, curp_tutor = COALESCE(excluded.curp_tutor, paciente.curp_tutor), "
                        + "id_grupo = excluded.id_grupo, egresado = 0")) {
            p.setString(1, curp);
            p.setString(2, (a.nombre() + " " + a.apellidos()).trim());
            p.setString(3, a.fechaNacimiento() == null ? "" : a.fechaNacimiento());
            p.setString(4, etiqueta);
            p.setString(5, curpTutor);
            if (idGrupo == null) p.setNull(6, java.sql.Types.INTEGER); else p.setInt(6, idGrupo);
            p.executeUpdate();
        }
        if (vacioANull(a.matricula()) != null) {
            try (PreparedStatement p = local.prepareStatement(
                    "INSERT INTO paciente_matricula(curp, matricula) VALUES(?, ?) ON CONFLICT(curp) DO UPDATE SET matricula = excluded.matricula")) {
                p.setString(1, curp);
                p.setString(2, a.matricula());
                p.executeUpdate();
            }
        }
    }

    /**
     * Guarda el tutor y devuelve su clave local (o null si el portal no tiene tutor para el alumno).
     * Si el alumno ya tenía un tutor aquí, se actualiza ese mismo (no se crea un duplicado).
     * Si no, la clave se arma con el correo o el teléfono, que el portal no repite entre tutores.
     */
    private static String tutor(Connection local, String curpAlumno, ClienteSuite.AlumnoPortal a) throws SQLException {
        String nombre = vacioANull(a.tutorNombre());
        if (nombre == null) return null;
        String clave = leerTexto(local, "SELECT curp_tutor FROM paciente WHERE curp = ?", curpAlumno);
        if (clave == null) {
            String correo = vacioANull(a.tutorCorreo());
            String telefono = vacioANull(a.tutorTelefono());
            if (correo != null) clave = "PT-" + correo.toLowerCase(Locale.ROOT);
            else if (telefono != null) clave = "PT-TEL-" + telefono.replaceAll("\\D", "");
            else clave = "PT-ALUMNO-" + curpAlumno;
        }
        try (PreparedStatement t = local.prepareStatement(
                "INSERT INTO tutor (curp, nombre, telefono, correo) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT(curp) DO UPDATE SET nombre = excluded.nombre, telefono = excluded.telefono, correo = excluded.correo")) {
            t.setString(1, clave);
            t.setString(2, nombre);
            t.setString(3, a.tutorTelefono());
            t.setString(4, a.tutorCorreo() == null ? "" : a.tutorCorreo());
            t.executeUpdate();
        }
        return clave;
    }

    private static String leerTexto(Connection c, String sql, String valor) throws SQLException {
        try (PreparedStatement p = c.prepareStatement(sql)) {
            p.setString(1, valor);
            try (ResultSet r = p.executeQuery()) { return r.next() ? vacioANull(r.getString(1)) : null; }
        }
    }

    private static String vacioANull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
