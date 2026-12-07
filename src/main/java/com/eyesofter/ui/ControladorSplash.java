package com.eyesofter.ui;

import com.eyesofter.config.AppConfig;
import com.eyesofter.config.ConfiguracionUsuarios;
import com.eyesofter.config.SesionGuardada;
import com.eyesofter.config.SesionPortal;
import com.eyesofter.sincronizacion.VinculacionAutomatica;
import com.eyesofter.db.GestorBaseDatos;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.stage.Stage;
import javafx.util.Duration;

/** Inicialización visual de los servicios locales antes de solicitar acceso. */
public class ControladorSplash implements ControladorDeVista {
    @FXML private ProgressBar barraProgreso;
    @FXML private Label lblEstado;
    private Stage stage;

    public static void mostrarVentana(Stage stage) {
        Navegador.mostrar(stage, "/fxml/Splash.fxml", "EYESOFTER · Inicialización");
    }

    @Override
    public void setStage(Stage stage) {
        this.stage = stage;
        AppConfig.cargar();
        TemaAplicacion.cargar();
        ConfiguracionUsuarios.cargar();
        GestorBaseDatos.inicializarBaseDatos();
        // Cola de envío al portal: retoma lo pendiente de sesiones anteriores (C-RFNN-03).
        com.eyesofter.sincronizacion.ColaSincronizacion.iniciar();
        // Conexión directa (fase 2): trae los alumnos del portal al iniciar y cada 2 minutos.
        com.eyesofter.db.AlumnosSuite.iniciarDescargaAutomatica();
        // Por la API (sin contraseña de la base): grupos y alumnos del portal cada 15 s.
        com.eyesofter.sincronizacion.DescargaPortal.iniciar();
        iniciarCarga();
    }

    private void iniciarCarga() {
        String[] estados = {
                "Cargando la configuración local…",
                "Verificando la base de datos clínica local…",
                "Preparando los módulos de voz y visión…",
                "Sistema listo para iniciar una sesión."
        };
        Timeline linea = new Timeline(new KeyFrame(Duration.millis(500), evento -> {
            double progreso = Math.min(1.0, barraProgreso.getProgress() + 0.25);
            barraProgreso.setProgress(progreso);
            int indice = Math.min(estados.length - 1, (int) Math.ceil(progreso * estados.length) - 1);
            lblEstado.setText(estados[Math.max(0, indice)]);
            if (progreso >= 1.0) abrirSiguientePantalla();
        }));
        linea.setCycleCount(4);
        linea.play();
    }

    /**
     * Si la sesión quedó abierta la última vez (no se pulsó «Cerrar sesión»), entra directo al
     * panel; si no, muestra la pantalla de acceso.
     */
    private void abrirSiguientePantalla() {
        if (!SesionGuardada.restaurar()) {
            Navegador.mostrar(stage, "/fxml/Acceso.fxml", "EYESOFTER · Iniciar sesión");
            return;
        }
        Navegador.mostrar(stage, "/fxml/PanelAdministrativo.fxml", "EYESOFTER · Panel de control");
        String token = SesionPortal.token();
        if (SesionPortal.actual() != null && token.isBlank()) {
            // Cuenta del portal cuyo token ya venció: lo local funciona; «Portal en vivo» no.
            Animaciones.aviso(stage, "Tu sesión sigue abierta, pero la conexión con el portal venció. "
                    + "Para ver «Portal en vivo», cierra sesión y vuelve a entrar.");
        } else if (!token.isBlank()) {
            // Igual que al iniciar sesión: deja el equipo conectado a la escuela y baja los datos.
            Thread hilo = new Thread(() -> VinculacionAutomatica.asegurar(token), "vincular-sesion-guardada");
            hilo.setDaemon(true);
            hilo.start();
        }
    }
}
