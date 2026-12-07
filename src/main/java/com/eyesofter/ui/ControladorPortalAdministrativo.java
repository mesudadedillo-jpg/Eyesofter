package com.eyesofter.ui;

import com.eyesofter.config.AppConfig;
import com.eyesofter.config.SesionPortal;
import com.eyesofter.sincronizacion.ClienteSuite;
import com.eyesofter.sincronizacion.DatosPortal;
import com.eyesofter.sincronizacion.DiagnosticoPortal;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * "Portal en vivo": lo que la cuenta con la que se inició sesión ve en el portal web y en la app
 * (avisos, tamizajes de sus escuelas, quién leyó su resultado y comprobantes por revisar).
 *
 * <p>Se consulta con el token de la sesión cada 5 s mientras la vista está en pantalla
 * (C-RC-02), en un hilo aparte para no congelar la ventana, y nunca dos consultas a la vez.
 */
public class ControladorPortalAdministrativo implements VistaAdministrativa {
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

    @FXML private Label lblCuenta, lblEstado, lblNoLeidas, lblTamizajes, lblSinLeer, lblComprobantes;
    @FXML private TableView<DatosPortal.Aviso> tablaAvisos;
    @FXML private TableView<DatosPortal.Tamizaje> tablaTamizajes;
    @FXML private TableView<DatosPortal.Seguimiento> tablaSeguimiento;
    @FXML private TableView<DatosPortal.Comprobante> tablaComprobantes;
    @FXML private TableView<ClienteSuite.GrupoPortal> tablaGrupos;
    @FXML private TableView<ClienteSuite.AlumnoPortal> tablaAlumnos;
    @FXML private Label lblGrupos;
    @FXML private VBox cajaDiagnostico;
    @FXML private Label lblDiagnosticoTitulo, lblDiagnostico;

    private final AtomicBoolean consultando = new AtomicBoolean(false);
    private boolean detenido;
    /** Última respuesta de GET /api/escritorio/equipo; se vuelve a pedir al abrir la vista y con «Actualizar». */
    private volatile ClienteSuite.Respuesta equipo;

    @FXML private void initialize() {
        SesionPortal.Cuenta cuenta = SesionPortal.actual();
        if (cuenta != null)
            lblCuenta.setText("Cuenta " + cuenta.correo() + " (" + cuenta.rolVisible() + "). Lo mismo que ve en el portal web y en la app, actualizado cada 5 s.");

        columna(tablaAvisos, "FECHA", 175, a -> fecha(a.creadaEn()));
        columna(tablaAvisos, "NUEVO", 95, a -> a.leida() ? "" : "●");
        columna(tablaAvisos, "TÍTULO", 220, DatosPortal.Aviso::titulo);
        columna(tablaAvisos, "MENSAJE", 520, DatosPortal.Aviso::mensaje);
        tablaAvisos.setRowFactory(t -> {
            TableRow<DatosPortal.Aviso> fila = new TableRow<>();
            fila.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !fila.isEmpty() && !fila.getItem().leida()) marcarLeida(fila.getItem());
            });
            return fila;
        });

        columna(tablaTamizajes, "FECHA", 100, DatosPortal.Tamizaje::fecha);
        columna(tablaTamizajes, "FOLIO", 130, DatosPortal.Tamizaje::folio);
        columna(tablaTamizajes, "ALUMNO", 220, DatosPortal.Tamizaje::alumno);
        columna(tablaTamizajes, "GRUPO", 80, DatosPortal.Tamizaje::gradoGrupo);
        // Color + texto: el semáforo nunca depende solo del color (C-RC-10).
        columna(tablaTamizajes, "RESULTADO", 260, t -> icono(t.semaforo()) + " " + t.semaforoTexto());
        columna(tablaTamizajes, "CAMPAÑA", 170, DatosPortal.Tamizaje::campana);

        columna(tablaSeguimiento, "ENVIADO", 175, s -> fecha(s.creadaEn()));
        columna(tablaSeguimiento, "ALUMNO", 200, DatosPortal.Seguimiento::alumno);
        columna(tablaSeguimiento, "TUTOR", 210, DatosPortal.Seguimiento::tutor);
        columna(tablaSeguimiento, "LEÍDO", 190, s -> s.leida() ? "✔ " + fecha(s.leidaEn()) : "Sin leer");
        columna(tablaSeguimiento, "RECORDATORIOS", 120, s -> String.valueOf(s.recordatorios()));
        columna(tablaSeguimiento, "LLEGÓ POR", 140, s -> s.entregadaPor().isEmpty() ? "Solo bandeja" : String.join(", ", s.entregadaPor()));

        columna(tablaComprobantes, "SUBIDO", 175, c -> fecha(c.subidoEn()));
        columna(tablaComprobantes, "ALUMNO", 200, DatosPortal.Comprobante::alumno);
        columna(tablaComprobantes, "TUTOR", 220, DatosPortal.Comprobante::tutor);
        columna(tablaComprobantes, "TIPO", 170, c -> "RECETA".equals(c.tipo()) ? "Receta" : "Comprobante de lentes");
        columna(tablaComprobantes, "ESTADO", 120, DatosPortal.Comprobante::estado);

        columna(tablaGrupos, "GRUPO", 150, g -> g.grado() + "° " + g.grupo() + " · " + g.nivel());
        columna(tablaGrupos, "ALUMNOS", 90, g -> String.valueOf(g.alumnos()));
        columna(tablaGrupos, "EVALUADOS", 150, g -> g.evaluados() + " (" + (g.alumnos() == 0 ? 0 : g.evaluados() * 100 / g.alumnos()) + " %)");
        columna(tablaAlumnos, "MATRÍCULA", 120, ClienteSuite.AlumnoPortal::matricula);
        columna(tablaAlumnos, "ALUMNO", 220, ClienteSuite.AlumnoPortal::nombreCompleto);
        columna(tablaAlumnos, "TUTOR", 200, ClienteSuite.AlumnoPortal::tutorNombre);
        columna(tablaAlumnos, "TELÉFONO", 120, ClienteSuite.AlumnoPortal::tutorTelefono);
        columna(tablaAlumnos, "SEGUIMIENTO", 300, ClienteSuite.AlumnoPortal::estadoSeguimiento);
        columna(tablaAlumnos, "ENTRA A LA APP", 190, ClienteSuite.AlumnoPortal::accesoAppTexto);
        tablaGrupos.getSelectionModel().selectedItemProperty().addListener((o, a, g) -> { if (g != null) cargarGrupo(g); });

        actualizarAhora();
        ActualizacionPeriodica.mientrasVisible(tablaAvisos, Duration.seconds(5), this::actualizarAhora);
    }

    @Override public void setPanelAdministrativo(ControladorPanelAdministrativo panel) { }

    /** Botón "Actualizar": también reintenta si se había detenido por falta de sesión. */
    @FXML private void reintentar() {
        detenido = false;
        equipo = null;
        actualizarAhora();
    }

    private void actualizarAhora() {
        if (detenido || !consultando.compareAndSet(false, true)) return;
        String token = SesionPortal.token();
        Thread hilo = new Thread(() -> {
            DatosPortal.Instantanea datos;
            try { datos = DatosPortal.consultar(token); }
            catch (Exception e) { datos = null; }
            DatosPortal.Instantanea fin = datos;
            // Grupos de la escuela: con la conexión del EQUIPO (no con la sesión).
            List<ClienteSuite.GrupoPortal> grupos = List.of();
            String errorGrupos;
            boolean gruposOk = false;
            if (AppConfig.TOKEN_EQUIPO.isBlank()) errorGrupos = "Este equipo no está conectado a la escuela: vaya a Configuración → Conexión con EYESOFTER Suite → «Conectar con mi cuenta».";
            else {
                try { grupos = ClienteSuite.grupos(); errorGrupos = ""; gruposOk = true; }
                catch (Exception e) { errorGrupos = e.getMessage(); }
            }
            List<ClienteSuite.GrupoPortal> finGrupos = grupos;
            String finError = errorGrupos;
            // Quién conectó el equipo y con qué escuelas (una vez; «Actualizar» lo vuelve a pedir).
            ClienteSuite.Respuesta eq = AppConfig.TOKEN_EQUIPO.isBlank() ? null : equipo;
            if (!AppConfig.TOKEN_EQUIPO.isBlank() && (eq == null || !eq.exito())) { eq = ClienteSuite.equipo(); equipo = eq; }
            SesionPortal.Cuenta cuenta = SesionPortal.actual();
            DiagnosticoPortal.Resultado diag = DiagnosticoPortal.evaluar(new DiagnosticoPortal.Entrada(
                    cuenta == null ? null : cuenta.correo(), !token.isBlank(), fin, eq,
                    gruposOk ? Integer.valueOf(grupos.size()) : null, errorGrupos));
            Platform.runLater(() -> {
                try {
                    mostrarDiagnostico(diag);
                    mostrar(fin);
                    lblGrupos.setText(finError.isBlank() ? "Elija un grupo para ver a sus alumnos, sus tutores y cómo va su seguimiento." : "⚠ " + finError);
                    reemplazar(tablaGrupos, finGrupos);
                } finally { consultando.set(false); }
            });
        }, "portal-en-vivo");
        hilo.setDaemon(true);
        hilo.start();
    }

    private void mostrarDiagnostico(DiagnosticoPortal.Resultado r) {
        String simbolo = switch (r.nivel()) { case OK -> "✓ "; case AVISO -> "⚠ "; case ERROR -> "✗ "; };
        lblDiagnosticoTitulo.setText(simbolo + r.titulo());
        lblDiagnostico.setText(r.texto());
        cajaDiagnostico.getStyleClass().removeAll("diagnostico-ok", "diagnostico-aviso", "diagnostico-error");
        cajaDiagnostico.getStyleClass().add(switch (r.nivel()) { case OK -> "diagnostico-ok"; case AVISO -> "diagnostico-aviso"; case ERROR -> "diagnostico-error"; });
    }

    private void mostrar(DatosPortal.Instantanea d) {
        if (d == null) { lblEstado.setText("⚠ No se pudo consultar el portal."); return; }
        if (!d.exito() && d.bandeja().avisos().isEmpty() && d.tamizajes().isEmpty()) {
            lblEstado.setText("⚠ " + d.error());
            // Sin sesión válida no tiene caso seguir preguntando cada 5 s.
            if (d.sesionVencida() || SesionPortal.token().isBlank()) detenido = true;
            return;
        }
        lblEstado.setText("● En línea · actualizado a las " + LocalTime.now(ZONA).format(HORA)
                + (d.exito() ? "" : "  ·  ⚠ " + d.error()));
        lblNoLeidas.setText(String.valueOf(d.bandeja().noLeidas()));
        lblTamizajes.setText(String.valueOf(d.tamizajes().size()));
        lblSinLeer.setText(String.valueOf(d.seguimiento().stream().filter(s -> !s.leida()).count()));
        lblComprobantes.setText(String.valueOf(d.comprobantes().size()));
        reemplazar(tablaAvisos, d.bandeja().avisos());
        reemplazar(tablaTamizajes, d.tamizajes());
        reemplazar(tablaSeguimiento, d.seguimiento());
        reemplazar(tablaComprobantes, d.comprobantes());
    }

    private void cargarGrupo(ClienteSuite.GrupoPortal g) {
        Thread hilo = new Thread(() -> {
            List<ClienteSuite.AlumnoPortal> lista;
            String error = "";
            try { lista = ClienteSuite.alumnosDelGrupo(g); }
            catch (Exception e) { lista = List.of(); error = e.getMessage(); }
            List<ClienteSuite.AlumnoPortal> fin = lista;
            String finError = error;
            Platform.runLater(() -> {
                tablaAlumnos.setItems(FXCollections.observableArrayList(fin));
                if (!finError.isBlank()) lblGrupos.setText("⚠ " + finError);
            });
        }, "portal-grupo");
        hilo.setDaemon(true);
        hilo.start();
    }

    private void marcarLeida(DatosPortal.Aviso aviso) {
        String token = SesionPortal.token();
        Thread hilo = new Thread(() -> {
            DatosPortal.marcarLeida(token, aviso.id());
            Platform.runLater(this::actualizarAhora);
        }, "portal-leida");
        hilo.setDaemon(true);
        hilo.start();
    }

    /** Conserva la fila seleccionada al refrescar, para que la tabla no "salte" cada 5 s. */
    private static <T> void reemplazar(TableView<T> tabla, List<T> datos) {
        int seleccion = tabla.getSelectionModel().getSelectedIndex();
        if (tabla.getItems().equals(datos)) return;
        tabla.setItems(FXCollections.observableArrayList(datos));
        if (seleccion >= 0 && seleccion < datos.size()) tabla.getSelectionModel().select(seleccion);
    }

    private static <T> void columna(TableView<T> tabla, String titulo, double ancho, Function<T, String> valor) {
        TableColumn<T, String> c = new TableColumn<>(titulo);
        c.setPrefWidth(ancho);
        c.setCellValueFactory(f -> new ReadOnlyStringWrapper(valor.apply(f.getValue())));
        tabla.getColumns().add(c);
    }

    private static String icono(String semaforo) {
        return switch (semaforo == null ? "" : semaforo) {
            case "ROJO" -> "🔴";
            case "AMARILLO" -> "🟡";
            case "VERDE" -> "🟢";
            default -> "•";
        };
    }

    /** Instante ISO-8601 UTC del servidor → hora de la Ciudad de México. */
    static String fecha(String iso) {
        if (iso == null || iso.isBlank()) return "";
        try { return FECHA_HORA.format(Instant.parse(iso).atZone(ZONA)); }
        catch (Exception e) { return iso; }
    }
}
