package com.eyesofter.sincronizacion;

import com.eyesofter.db.GestorBaseDatos;
import com.eyesofter.registro.Curp;
import com.google.gson.JsonObject;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Registra en el portal al alumno capturado en el escritorio ({@code POST /api/escritorio/alumnos}).
 * Con eso el escritorio ya no depende de que alguien lo dé de alta antes en el portal: basta su
 * CURP, nombre y grado/grupo. El tutor es opcional (se asigna después aquí o en el portal); si el
 * alumno ya existe, el servidor no pisa nada y solo completa la CURP o el tutor que faltaba.
 */
public final class AltaAlumnoPortal {

    /** Resultado: {@code matricula} si quedó registrado; si no, {@code reintentar} dice si fue la red. */
    public record Resultado(String matricula, boolean reintentar, String motivo) {
        public boolean listo() { return matricula != null && !matricula.isBlank(); }
    }

    private static final Pattern GRADO_GRUPO = Pattern.compile("([1-6])\\s*[°º]?\\s*(?:grado)?\\s*[-/]?\\s*([A-Fa-f])\\b");

    private AltaAlumnoPortal() { }

    /** "Lucía Ruiz Pérez" → ("Lucía", "Ruiz Pérez"): en México los dos últimos son los apellidos. */
    static String[] separarNombre(String completo) {
        String[] p = completo == null ? new String[0] : completo.trim().split("\\s+");
        if (p.length < 2) return new String[]{completo == null ? "" : completo.trim(), ""};
        int apellidos = p.length >= 3 ? 2 : 1;
        return new String[]{String.join(" ", java.util.Arrays.copyOfRange(p, 0, p.length - apellidos)),
                String.join(" ", java.util.Arrays.copyOfRange(p, p.length - apellidos, p.length))};
    }

    /** "3° B - Primaria", "3B", "2 C secundaria" → {nivel, grado, grupo}; null si no se entiende. */
    static String[] nivelGradoGrupo(String gradoGrupo) {
        if (gradoGrupo == null) return null;
        Matcher m = GRADO_GRUPO.matcher(gradoGrupo);
        if (!m.find()) return null;
        String nivel = gradoGrupo.toLowerCase(Locale.ROOT).contains("sec") ? "Secundaria" : "Primaria";
        return new String[]{nivel, m.group(1), m.group(2).toUpperCase(Locale.ROOT)};
    }

    /** Cuerpo de la petición, o null con el motivo en {@code problema[0]}. */
    static JsonObject cuerpo(GestorBaseDatos.PacienteInfo p, String matricula, String[] problema) {
        String curp = Curp.normalizar(p.curp);
        if (!Curp.esValida(curp)) { problema[0] = "El folio " + p.curp + " no es una CURP: escriba la CURP del alumno o su matrícula del portal."; return null; }
        String[] ngg = nivelGradoGrupo(p.gradoGrupo);
        if (ngg == null) { problema[0] = "Escriba el grado y grupo del alumno (por ejemplo 3° B) para registrarlo en el portal."; return null; }
        String[] nombre = separarNombre(p.nombre);
        if (nombre[1].isBlank()) { problema[0] = "Escriba el nombre completo del alumno (nombre y apellidos) para registrarlo en el portal."; return null; }

        JsonObject o = new JsonObject();
        o.addProperty("curp", curp);
        o.addProperty("nombre", nombre[0]);
        o.addProperty("apellidos", nombre[1]);
        if (p.fechaNacimiento != null && !p.fechaNacimiento.isBlank()) o.addProperty("fechaNacimiento", p.fechaNacimiento.trim());
        // El servidor pide la edad junto con la CURP; se calcula con la fecha de nacimiento (hora de México).
        java.time.LocalDate nacimiento = Curp.fechaNacimiento(curp);
        try { if (p.fechaNacimiento != null && !p.fechaNacimiento.isBlank()) nacimiento = java.time.LocalDate.parse(p.fechaNacimiento.trim()); } catch (Exception ignored) { }
        if (nacimiento != null)
            o.addProperty("edad", java.time.Period.between(nacimiento, java.time.LocalDate.now(java.time.ZoneId.of("America/Mexico_City"))).getYears());
        o.addProperty("nivel", ngg[0]);
        o.addProperty("grado", Integer.parseInt(ngg[1]));
        o.addProperty("grupo", ngg[2]);
        if (matricula != null && !matricula.isBlank()) o.addProperty("matricula", matricula.trim());
        // El tutor solo se manda completo (el portal pide su teléfono de 10 dígitos): si falta, el alumno
        // queda "Aún sin tutor" y se asigna después.
        String tel = p.telefonoTutor == null ? "" : p.telefonoTutor.replaceAll("\\D", "");
        String[] tutor = separarNombre(p.nombreTutor);
        if (!tutor[0].isBlank() && !tutor[1].isBlank() && tel.length() == 10) {
            JsonObject t = new JsonObject();
            t.addProperty("nombre", tutor[0]);
            t.addProperty("apellidos", tutor[1]);
            t.addProperty("telefono", tel);
            if (p.correoTutor != null && p.correoTutor.contains("@")) t.addProperty("correo", p.correoTutor.trim());
            o.add("tutor", t);
        }
        return o;
    }

    /** Registra (o completa) al alumno en el portal y devuelve su matrícula. */
    public static Resultado registrar(String curp, String matriculaConocida) {
        GestorBaseDatos.PacienteInfo p = GestorBaseDatos.buscarPacientePorCurp(curp);
        if (p == null) return new Resultado(null, false, "El alumno no está en el registro de este equipo.");
        String[] problema = new String[1];
        JsonObject o = cuerpo(p, matriculaConocida, problema);
        if (o == null) return new Resultado(null, false, problema[0]);
        ClienteSuite.Respuesta r = ClienteSuite.registrarAlumno(o.toString());
        if (r.exito()) {
            JsonObject a = r.json().has("alumno") ? r.json().getAsJsonObject("alumno") : new JsonObject();
            String m = a.has("matricula") && !a.get("matricula").isJsonNull() ? a.get("matricula").getAsString() : null;
            return new Resultado(m, false, null);
        }
        if (r.codigo() == 400 || r.codigo() == 409) return new Resultado(null, false, "El portal no pudo registrar al alumno: " + r.mensajeError());
        if (r.codigo() == 404) return new Resultado(null, false, "El servidor de la Suite aún no registra alumnos desde el escritorio: capture su matrícula del portal.");
        return new Resultado(null, true, r.codigo() == 0 ? r.cuerpo() : "El servidor respondió " + r.codigo() + ".");
    }
}
