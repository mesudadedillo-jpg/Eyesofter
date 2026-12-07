package com.eyesofter.ui;

import com.eyesofter.config.ConfiguracionUsuarios;
import com.eyesofter.config.SesionPortal;
import com.eyesofter.sincronizacion.GoogleEscritorio;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.function.Supplier;

/**
 * Gestiona el acceso del personal antes de habilitar los módulos clínicos.
 * <ul>
 *   <li>Si el usuario escrito es un CORREO, se entra con la cuenta del portal (servidor de
 *       EYESOFTER Suite → PostgreSQL), con respaldo sin internet ({@link SesionPortal}).</li>
 *   <li>Si no lleva "@", es un usuario local del equipo (como antes).</li>
 *   <li>"Iniciar sesión con Google" abre el navegador ({@link GoogleEscritorio}).</li>
 * </ul>
 * Todos los errores se muestran dentro de la tarjeta, sin ventanas emergentes.
 */
public class ControladorAcceso implements ControladorDeVista {
    @FXML private TextField txtUsuario;
    @FXML private PasswordField txtContrasena;
    /** Código de la verificación en dos pasos; aparece solo cuando el servidor lo pide. */
    @FXML private TextField txtCodigo;
    @FXML private Button btnAccesoInicial;
    @FXML private Button btnIniciar;
    @FXML private Button btnGoogle;
    @FXML private ProgressIndicator progreso;
    @FXML private VBox tarjeta;
    /** Mensaje de error debajo de los campos (sustituye a la ventana emergente). */
    @FXML private Label lblError;
    @FXML private Label lblInfo;
    private Stage stage;
    /**
     * ID token de Google que espera el código de dos pasos. Así la persona no tiene que
     * volver a elegir su cuenta de Google después de escribir el código.
     */
    private String idTokenPendiente;

    @FXML
    private void initialize() {
        boolean conservarAviso = ConfiguracionUsuarios.conservaCredencialesIniciales();
        btnAccesoInicial.setVisible(conservarAviso);
        btnAccesoInicial.setManaged(conservarAviso);
        // Animaciones como en el portal: la tarjeta entra subiendo y aparece, y los botones responden al mouse.
        Animaciones.entrada(tarjeta);
        Animaciones.aplicarABotones(tarjeta);
        // Si cambia la cuenta, el código y el token de Google anteriores ya no sirven.
        txtUsuario.textProperty().addListener((o, a, n) -> { idTokenPendiente = null; ocultarCodigo(); });
        // El aviso de error se quita en cuanto la persona vuelve a escribir.
        txtUsuario.textProperty().addListener((o, a, n) -> ocultarError());
        txtContrasena.textProperty().addListener((o, a, n) -> ocultarError());
        txtCodigo.textProperty().addListener((o, a, n) -> ocultarError());
    }

    @Override
    public void setStage(Stage stage) {
        this.stage = stage;
    }

    @FXML
    private void iniciarSesion() {
        String usuario = txtUsuario.getText().trim();
        String contrasena = txtContrasena.getText();
        // Google ya confirmó a la persona y solo falta el código de dos pasos.
        if (idTokenPendiente != null && txtCodigo.isVisible()) {
            String token = idTokenPendiente;
            String codigo = txtCodigo.getText();
            enSegundoPlano(() -> SesionPortal.iniciarConGoogle(token, codigo));
            return;
        }
        if (usuario.isBlank() || contrasena.isBlank()) {
            mostrarError("Escribe tu correo (o usuario local) y tu contraseña.");
            return;
        }
        // Cuenta del portal (PostgreSQL, por medio del servidor).
        if (SesionPortal.esCorreo(usuario)) {
            String codigo = txtCodigo.isVisible() ? txtCodigo.getText() : null;
            enSegundoPlano(() -> SesionPortal.iniciar(usuario, contrasena, codigo));
            return;
        }
        long bloqueo = ConfiguracionUsuarios.minutosBloqueo(usuario);
        if (bloqueo > 0) {
            mostrarError("Cuenta bloqueada por " + ConfiguracionUsuarios.INTENTOS_MAXIMOS
                    + " intentos fallidos. Intente de nuevo en " + bloqueo + " minuto(s).");
            return;
        }
        boolean inicial = ConfiguracionUsuarios.conservaCredencialesIniciales();
        if (!ConfiguracionUsuarios.validarCredenciales(usuario, contrasena)) {
            long ahora = ConfiguracionUsuarios.minutosBloqueo(usuario);
            mostrarError(ahora > 0
                    ? "Demasiados intentos fallidos. La cuenta quedó bloqueada " + ahora + " minutos."
                    : "Usuario o contraseña incorrectos.");
            txtContrasena.clear();
            return;
        }
        // Primer uso: la contraseña de fábrica (root) debe cambiarse antes de entrar.
        if (inicial && !exigirCambioContrasenaInicial(usuario, contrasena)) return;

        // Se guarda el usuario que acaba de iniciar sesión
        SesionPortal.cerrar();
        ConfiguracionUsuarios.setUsuarioSesionActual(usuario);
        // La sesión se conserva aunque se cierre la app, hasta pulsar «Cerrar sesión».
        com.eyesofter.config.SesionGuardada.guardarLocal(ConfiguracionUsuarios.getUsuarioSesionActual());

        Navegador.mostrar(stage, "/fxml/PanelAdministrativo.fxml", "EYESOFTER · Panel de control");
    }

    /**
     * "Iniciar sesión con Google": abre el navegador, espera a que la persona elija su cuenta y
     * manda el ID token al servidor. La ventana deja de estar "siempre encima" mientras tanto,
     * porque si no el navegador quedaría escondido detrás del modo quiosco.
     */
    @FXML
    private void iniciarConGoogle() {
        ocultarError();
        if (!GoogleEscritorio.configurado()) {
            mostrarError("El inicio con Google aún no está configurado en este equipo. Entra con tu correo y contraseña.");
            return;
        }
        mostrarInfo("Se abrió tu navegador. Elige tu cuenta de Google y vuelve aquí.");
        boolean encima = stage != null && stage.isAlwaysOnTop();
        if (stage != null) stage.setAlwaysOnTop(false);
        enSegundoPlano(() -> {
            try {
                String token = GoogleEscritorio.obtenerIdToken();
                SesionPortal.Resultado r = SesionPortal.iniciarConGoogle(token, null);
                // Cuenta con verificación en dos pasos: se guarda el token para usarlo con el código.
                if (r.requiereCodigo()) idTokenPendiente = token;
                return r;
            } catch (IllegalStateException e) {
                return new SesionPortal.Resultado(false, e.getMessage(), "", null, false);
            } finally {
                Platform.runLater(() -> {
                    if (stage != null) { stage.setAlwaysOnTop(encima); stage.toFront(); }
                });
            }
        });
    }

    /**
     * Hace el intento en otro hilo (la red puede tardar) y, al terminar, vuelve al hilo de
     * JavaFX para mostrar el resultado. Mientras tanto los botones se desactivan.
     */
    private void enSegundoPlano(Supplier<SesionPortal.Resultado> intento) {
        ocultarError();
        ocupado(true);
        Thread hilo = new Thread(() -> {
            SesionPortal.Resultado r;
            try { r = intento.get(); }
            catch (Exception e) { r = new SesionPortal.Resultado(false, "No se pudo iniciar sesión: " + e.getMessage(), "", null, false); }
            SesionPortal.Resultado fin = r;
            Platform.runLater(() -> alTerminar(fin));
        }, "inicio-sesion");
        hilo.setDaemon(true);
        hilo.start();
    }

    private void alTerminar(SesionPortal.Resultado r) {
        ocupado(false);
        if (r.exito()) {
            idTokenPendiente = null;
            ConfiguracionUsuarios.setUsuarioSesionActual(r.cuenta().correo());
            // Se guarda la cuenta y su token para no pedir la contraseña al volver a abrir la app.
            com.eyesofter.config.SesionGuardada.guardarPortal(r.cuenta(), SesionPortal.token());
            Navegador.mostrar(stage, "/fxml/PanelAdministrativo.fxml", "EYESOFTER · Panel de control");
            if (r.sinConexion()) Animaciones.aviso(stage, "Entraste sin conexión con la última cuenta usada en este equipo. "
                    + "Los tamizajes se guardan y se envían cuando vuelva el internet.");
            else conectarEquipo();
            return;
        }
        ocultarInfo();
        if (r.requiereCodigo()) {
            // El servidor pide el código de la app autenticadora: aparece el campo y se enfoca.
            txtCodigo.setVisible(true);
            txtCodigo.setManaged(true);
            if ("CODIGO_2FA_INVALIDO".equals(r.clave())) txtCodigo.clear();
            Animaciones.aparecer(txtCodigo);
            txtCodigo.requestFocus();
            if ("REQUIERE_2FA".equals(r.clave())) { mostrarInfo(r.mensaje()); return; }
        } else if (!"SIN_CONEXION".equals(r.clave())) {
            txtContrasena.clear();
        }
        mostrarError(r.mensaje());
    }

    /** Con la sesión recién abierta, deja el equipo conectado a la escuela (si aún no lo estaba). */
    private void conectarEquipo() {
        String token = com.eyesofter.config.SesionPortal.token();
        Stage ventana = stage;
        Thread hilo = new Thread(() -> {
            var v = com.eyesofter.sincronizacion.VinculacionAutomatica.asegurar(token);
            if (!v.mensaje().isBlank()) Platform.runLater(() -> Animaciones.aviso(ventana, v.mensaje()));
        }, "vincular-con-sesion");
        hilo.setDaemon(true);
        hilo.start();
    }

    private void ocupado(boolean si) {
        btnIniciar.setDisable(si);
        btnGoogle.setDisable(si);
        progreso.setVisible(si);
    }

    private void ocultarCodigo() {
        if (txtCodigo == null) return;
        txtCodigo.clear();
        txtCodigo.setVisible(false);
        txtCodigo.setManaged(false);
    }

    private void mostrarInfo(String mensaje) {
        lblInfo.setText(mensaje);
        lblInfo.setVisible(true);
        lblInfo.setManaged(true);
    }

    private void ocultarInfo() {
        lblInfo.setVisible(false);
        lblInfo.setManaged(false);
    }

    private boolean exigirCambioContrasenaInicial(String usuario, String actual) {
        Dialog<ButtonType> dialogo = new Dialog<>();
        dialogo.setTitle("Cambie la contraseña inicial");
        dialogo.setHeaderText("Por seguridad, la contraseña de fábrica debe cambiarse en el primer acceso.");
        PasswordField nueva = new PasswordField(); nueva.setPromptText("Mínimo 8 caracteres, letras y números");
        PasswordField confirmar = new PasswordField(); confirmar.setPromptText("Repita la contraseña");
        Label regla = new Label("Use al menos 8 caracteres con letras y números.");
        regla.setWrapText(true);
        GridPane campos = new GridPane(); campos.setHgap(10); campos.setVgap(10);
        campos.addRow(0, new Label("Nueva contraseña"), nueva);
        campos.addRow(1, new Label("Confirmar"), confirmar);
        campos.add(regla, 0, 2, 2, 1);
        dialogo.getDialogPane().setContent(campos);
        dialogo.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        while (true) {
            var r = dialogo.showAndWait();
            if (r.isEmpty() || r.get() != ButtonType.OK) return false;
            if (!nueva.getText().equals(confirmar.getText())) { regla.setText("Las contraseñas no coinciden."); continue; }
            if (ConfiguracionUsuarios.cambiarContrasena(usuario, actual, nueva.getText())) return true;
            regla.setText("La contraseña debe tener al menos 8 caracteres, con letras y números, y no puede ser «root».");
        }
    }


    @FXML
    private void mostrarAccesoInicial() {
        if (!ConfiguracionUsuarios.conservaCredencialesIniciales()) return;
        Alert aviso = new Alert(Alert.AlertType.INFORMATION, "Cuenta inicial: root\nContraseña inicial: root\n\nAl entrar por primera vez se le pedirá cambiarla. Las contraseñas se guardan cifradas (hash) en el equipo.", ButtonType.OK);
        aviso.setHeaderText("Acceso inicial de EyeSofter");
        AvisoEnVentana.mostrar(aviso);
    }

    /**
     * Crear cuentas exige autenticarse con una cuenta existente: antes cualquiera podía
     * crearse una cuenta desde esta pantalla y entrar a los expedientes.
     */
    @FXML private void agregarUsuario() {
        Dialog<ButtonType> autorizacion = new Dialog<>();
        autorizacion.setTitle("Autorizar nueva cuenta");
        autorizacion.setHeaderText("Una persona con cuenta debe autorizar el alta.");
        TextField usuarioAut = new TextField(); usuarioAut.setPromptText("Usuario existente");
        PasswordField claveAut = new PasswordField(); claveAut.setPromptText("Contraseña");
        GridPane datosAut = new GridPane(); datosAut.setHgap(10); datosAut.setVgap(10);
        datosAut.addRow(0, new Label("Usuario"), usuarioAut);
        datosAut.addRow(1, new Label("Contraseña"), claveAut);
        autorizacion.getDialogPane().setContent(datosAut);
        autorizacion.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        var respuestaAut = autorizacion.showAndWait();
        if (respuestaAut.isEmpty() || respuestaAut.get() != ButtonType.OK) return;
        if (ConfiguracionUsuarios.conservaCredencialesIniciales()
                || !ConfiguracionUsuarios.validarCredenciales(usuarioAut.getText(), claveAut.getText())) {
            mostrarError("No se autorizó: credenciales incorrectas, o primero debe cambiarse la contraseña inicial iniciando sesión.");
            return;
        }
        Dialog<ButtonType> dialogo = new Dialog<>();
        dialogo.setTitle("Agregar usuario local");
        TextField nombre = new TextField(); nombre.setPromptText("Nombre de usuario");
        PasswordField contrasena = new PasswordField(); contrasena.setPromptText("Mínimo 8 caracteres");
        TextField pregunta = new TextField(); pregunta.setPromptText("Ej. ¿Cuál es tu amigo de la infancia?");
        TextField respuesta = new TextField(); respuesta.setPromptText("Respuesta de verificación");
        GridPane campos = new GridPane(); campos.setHgap(10); campos.setVgap(10);
        campos.addRow(0, new Label("Usuario"), nombre);
        campos.addRow(1, new Label("Contraseña"), contrasena);
        campos.addRow(2, new Label("Pregunta de verificación"), pregunta);
        campos.addRow(3, new Label("Respuesta"), respuesta);
        dialogo.getDialogPane().setContent(campos);
        dialogo.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
        dialogo.showAndWait().filter(r -> r == ButtonType.OK).ifPresent(r -> {
            boolean creado = ConfiguracionUsuarios.agregarUsuario(nombre.getText(), contrasena.getText(), pregunta.getText(), respuesta.getText());
            Alert aviso = new Alert(creado ? Alert.AlertType.INFORMATION : Alert.AlertType.ERROR,
                    creado ? "Usuario local creado. Ya puede iniciar sesión." : "Completa usuario, contraseña, pregunta y respuesta. La contraseña debe tener al menos 8 caracteres con letras y números, y el usuario no debe existir.", ButtonType.OK);
            aviso.setHeaderText(creado ? "Cuenta registrada" : "No se pudo registrar la cuenta");
            AvisoEnVentana.mostrar(aviso);
        });
    }

    @FXML private void recuperarContrasena() {
        TextInputDialog usuarioDialogo = new TextInputDialog();
        usuarioDialogo.setTitle("Recuperar contraseña"); usuarioDialogo.setHeaderText("Verificación de cuenta"); usuarioDialogo.setContentText("Nombre de usuario:");
        usuarioDialogo.showAndWait().ifPresent(usuario -> {
            String pregunta = ConfiguracionUsuarios.obtenerPregunta(usuario);
            if (pregunta.isBlank()) { mostrarError("Esta cuenta no tiene una pregunta de verificación configurada. Solicita ayuda a la persona administradora."); return; }
            TextInputDialog respuestaDialogo = new TextInputDialog(); respuestaDialogo.setTitle("Recuperar contraseña"); respuestaDialogo.setHeaderText(pregunta); respuestaDialogo.setContentText("Respuesta:");
            respuestaDialogo.showAndWait().ifPresent(respuesta -> {
                Dialog<ButtonType> nuevoDialogo = new Dialog<>(); nuevoDialogo.setTitle("Nueva contraseña");
                PasswordField nueva = new PasswordField(); nueva.setPromptText("Mínimo 8 caracteres"); PasswordField confirmar = new PasswordField(); confirmar.setPromptText("Confirmar contraseña");
                GridPane campos = new GridPane(); campos.setHgap(10); campos.setVgap(10); campos.addRow(0, new Label("Nueva contraseña"), nueva); campos.addRow(1, new Label("Confirmar"), confirmar);
                nuevoDialogo.getDialogPane().setContent(campos); nuevoDialogo.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, ButtonType.OK);
                nuevoDialogo.showAndWait().filter(r -> r == ButtonType.OK).ifPresent(r -> {
                    boolean correcta = nueva.getText().equals(confirmar.getText()) && ConfiguracionUsuarios.recuperarContrasena(usuario, respuesta, nueva.getText());
                    Alert aviso = new Alert(correcta ? Alert.AlertType.INFORMATION : Alert.AlertType.ERROR, correcta ? "Contraseña actualizada. Ya puedes iniciar sesión." : "La respuesta no coincide o la contraseña no cumple el mínimo de 8 caracteres.", ButtonType.OK); aviso.setHeaderText(correcta ? "Recuperación completada" : "No se pudo recuperar"); AvisoEnVentana.mostrar(aviso);
                });
            });
        });
    }

    /**
     * Muestra el error en la misma pantalla: texto rojo bajo los campos, borde rojo en los
     * campos y una pequeña sacudida de la tarjeta (como el portal web). Se borra al escribir.
     */
    private void mostrarError(String mensaje) {
        lblError.setText("⚠  " + mensaje);
        lblError.setVisible(true);
        lblError.setManaged(true);
        for (javafx.scene.control.TextInputControl c : new javafx.scene.control.TextInputControl[]{txtUsuario, txtContrasena})
            if (!c.getStyleClass().contains("campo-con-error")) c.getStyleClass().add("campo-con-error");
        Animaciones.aparecer(lblError);
        Animaciones.sacudir(tarjeta);
    }

    private void ocultarError() {
        lblError.setVisible(false);
        lblError.setManaged(false);
        txtUsuario.getStyleClass().remove("campo-con-error");
        txtContrasena.getStyleClass().remove("campo-con-error");
    }
}