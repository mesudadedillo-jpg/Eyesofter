package com.eyesofter.sincronizacion;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Explica en palabras sencillas, en «Portal en vivo», por qué se ven (o no) los datos del portal:
 * revisa la sesión, la conexión del equipo con la escuela y cuántos alumnos tiene esa escuela en
 * el portal, y dice qué hacer. No consulta nada: recibe lo que ya se consultó (se puede probar
 * sin red).
 */
public final class DiagnosticoPortal {

    /** Escuela con la que trabaja el equipo y cuántos alumnos tiene en el portal. */
    public record Escuela(String nombre, int alumnos) { }

    /** Qué tan bien está todo: OK = se ven datos; AVISO = conectado pero algo no cuadra; ERROR = no hay datos. */
    public enum Nivel { OK, AVISO, ERROR }

    /**
     * Resultado para la pantalla. {@code titulo} es una línea corta; {@code pasos} las revisiones
     * (✓ / ⚠ / ✗) y {@code queHacer} la indicación, vacía si todo está bien.
     */
    public record Resultado(Nivel nivel, String titulo, List<String> pasos, String queHacer) {
        public String texto() {
            StringBuilder sb = new StringBuilder(String.join("\n", pasos));
            if (!queHacer.isBlank()) sb.append("\n\n➜ Qué hacer: ").append(queHacer);
            return sb.toString();
        }
    }

    /**
     * Lo consultado. {@code equipo} es la respuesta de {@code GET /api/escritorio/equipo} (null si
     * el equipo no tiene token); {@code grupos} null si la consulta de grupos falló con {@code errorGrupos}.
     */
    public record Entrada(String correoSesion, boolean haySesionEnLinea, DatosPortal.Instantanea datos,
                          ClienteSuite.Respuesta equipo, Integer grupos, String errorGrupos) { }

    private DiagnosticoPortal() { }

    public static Resultado evaluar(Entrada e) {
        List<String> pasos = new ArrayList<>();

        // 1. Sesión (avisos, tamizajes, seguimiento y comprobantes van con la sesión).
        if (e.correoSesion() == null || e.correoSesion().isBlank()) {
            pasos.add("✗ Sesión: entró con un usuario local de este equipo, no con su cuenta del portal.");
            return new Resultado(Nivel.ERROR, "No hay sesión del portal", pasos,
                    "Cierre sesión (menú de la izquierda, abajo) y vuelva a entrar con el correo y la contraseña que usa en la web.");
        }
        if (!e.haySesionEnLinea()) {
            pasos.add("✗ Sesión: " + e.correoSesion() + " entró SIN internet (respaldo del equipo).");
            return new Resultado(Nivel.ERROR, "Entró sin conexión", pasos,
                    "Revise el internet, cierre sesión y vuelva a entrar con " + e.correoSesion() + ".");
        }
        DatosPortal.Instantanea d = e.datos();
        if (d != null && d.sesionVencida()) {
            pasos.add("✗ Sesión: venció o la cuenta cambió en el portal (contraseña, rol o escuela).");
            return new Resultado(Nivel.ERROR, "La sesión ya no es válida", pasos,
                    "Cierre sesión y vuelva a entrar con " + e.correoSesion() + ".");
        }
        if (d == null || (!d.exito() && d.bandeja().avisos().isEmpty() && d.tamizajes().isEmpty())) {
            String motivo = d == null ? "no hubo respuesta" : d.error();
            pasos.add("✗ Servidor: no se pudieron leer los datos de " + e.correoSesion() + " (" + motivo + ").");
            return new Resultado(Nivel.ERROR, "No se pudo consultar el portal", pasos,
                    "Revise el internet y pulse «⟳ Actualizar». Si sigue igual, vaya a Configuración → «Comprobar conexión».");
        }
        pasos.add("✓ Sesión abierta con " + e.correoSesion() + ".");

        // 2. Equipo conectado a la escuela (los grupos y alumnos van con el equipo).
        if (e.equipo() == null) {
            pasos.add("✗ Este equipo no está conectado a ninguna escuela.");
            return new Resultado(Nivel.ERROR, "Falta conectar el equipo a la escuela", pasos,
                    "Configuración → Conexión con EYESOFTER Suite → «Conectar con mi cuenta».");
        }
        ClienteSuite.Respuesta eq = e.equipo();
        if (ClienteSuite.equipoNoVinculado(eq)) {
            pasos.add("✗ La conexión del equipo con la escuela ya no es válida (se cambió la contraseña o se desactivó la cuenta que lo autorizó).");
            return new Resultado(Nivel.ERROR, "Hay que volver a conectar el equipo", pasos,
                    "Configuración → Conexión con EYESOFTER Suite → «Desconectar este equipo» y luego «Conectar con mi cuenta».");
        }
        if (!eq.exito()) {
            pasos.add("✗ No se pudo revisar la conexión del equipo (" + (eq.codigo() == 0 ? eq.cuerpo() : eq.mensajeError()) + ").");
            return new Resultado(Nivel.ERROR, "No se pudo revisar el equipo", pasos, "Revise el internet y pulse «⟳ Actualizar».");
        }
        JsonObject j = eq.json();
        String autorizo = texto(j, "usuario");
        pasos.add("✓ Equipo conectado a la escuela" + (autorizo.isBlank() ? "" : " por " + autorizo) + ".");
        boolean otraCuenta = !autorizo.isBlank() && !autorizo.equalsIgnoreCase(e.correoSesion());
        if (otraCuenta)
            pasos.add("⚠ El equipo lo conectó " + autorizo + ", pero la sesión es de " + e.correoSesion()
                    + ": los grupos y alumnos son de las escuelas de " + autorizo + ".");

        // 3. Escuelas y alumnos (servidor desde 2026-12-07; uno anterior no manda "escuelas").
        List<Escuela> escuelas = escuelas(j);
        boolean servidorDiceEscuelas = j.has("escuelas");
        if (servidorDiceEscuelas && escuelas.isEmpty()) {
            pasos.add("✗ La cuenta " + (autorizo.isBlank() ? "que conectó el equipo" : autorizo) + " no tiene ninguna escuela asignada en el portal.");
            return new Resultado(Nivel.ERROR, "La cuenta no tiene escuela", pasos,
                    "En la web, Dirección debe asignarle una escuela (Usuarios → Editar → Escuelas). Después, aquí: «Desconectar este equipo» y «Conectar con mi cuenta».");
        }
        for (Escuela s : escuelas)
            pasos.add((s.alumnos() > 0 ? "✓ " : "⚠ ") + "Escuela «" + s.nombre() + "»: " + alumnos(s.alumnos()) + " en el portal.");

        if (e.grupos() == null) {
            pasos.add("✗ No se pudieron leer los grupos (" + e.errorGrupos() + ").");
            return new Resultado(Nivel.ERROR, "No se pudieron leer los grupos", pasos, "Pulse «⟳ Actualizar». Si sigue igual, vaya a Configuración → «Comprobar conexión».");
        }

        int totalAlumnos = escuelas.stream().mapToInt(Escuela::alumnos).sum();
        boolean sinAlumnos = servidorDiceEscuelas ? totalAlumnos == 0 : e.grupos() == 0;
        if (sinAlumnos) {
            String nombres = escuelas.isEmpty() ? "su escuela" : "«" + String.join("», «", escuelas.stream().map(Escuela::nombre).toList()) + "»";
            pasos.add("⚠ " + capital(nombres) + " todavía no tiene alumnos registrados en el portal, por eso no hay grupos.");
            return new Resultado(Nivel.AVISO, "Conectado, pero la escuela no tiene alumnos", pasos,
                    "Si en la web SÍ ve alumnos, en la web revise (arriba a la derecha) con qué correo entró y de qué escuela son esos alumnos: "
                            + "probablemente es otra cuenta (por ejemplo, la de Dirección) u otra escuela. Para ver aquí esos datos, "
                            + "en Configuración pulse «Conectar con otra cuenta…» y entre con esa misma cuenta, o pida a Dirección que asigne a "
                            + (otraCuenta ? autorizo : e.correoSesion()) + " la escuela de esos alumnos.");
        }
        if (otraCuenta)
            return new Resultado(Nivel.AVISO, "Conectado con otra cuenta", pasos,
                    "Si quiere ver aquí los alumnos de su propia escuela, en Configuración pulse «Desconectar este equipo» y luego «Conectar con mi cuenta».");
        pasos.add("✓ " + e.grupos() + (e.grupos() == 1 ? " grupo" : " grupos") + " con alumnos. Elija uno abajo para ver a sus alumnos.");
        return new Resultado(Nivel.OK, "Todo en orden: se ven los datos del portal", pasos, "");
    }

    /** Escuelas de la respuesta de {@code /api/escritorio/equipo}; vacía si el servidor no las manda. */
    public static List<Escuela> escuelas(JsonObject equipo) {
        List<Escuela> lista = new ArrayList<>();
        if (equipo == null || !equipo.has("escuelas") || !equipo.get("escuelas").isJsonArray()) return lista;
        JsonArray arr = equipo.getAsJsonArray("escuelas");
        for (JsonElement x : arr) {
            if (!x.isJsonObject()) continue;
            JsonObject o = x.getAsJsonObject();
            int n = o.has("alumnos") && !o.get("alumnos").isJsonNull() ? o.get("alumnos").getAsInt() : 0;
            lista.add(new Escuela(texto(o, "nombre"), n));
        }
        return lista;
    }

    private static String alumnos(int n) {
        return n == 1 ? "1 alumno" : n + " alumnos";
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    private static String texto(JsonObject o, String campo) {
        return o != null && o.has(campo) && !o.get(campo).isJsonNull() ? o.get(campo).getAsString() : "";
    }
}
