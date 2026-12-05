package com.eyesofter.ui;

import com.eyesofter.config.AppConfig;
import com.eyesofter.db.BaseDatosSuite;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Separator;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/**
 * Tarjeta de Configuración: conexión DIRECTA a la base PostgreSQL de EYESOFTER Suite (Railway).
 *
 * <p>Pide tres datos: la dirección de la base (con su contraseña), la llave de cifrado del
 * portal y el plantel de este equipo. Los dos primeros son secretos: se capturan en campos de
 * contraseña (se ven como puntos) y, una vez guardados, la tarjeta solo dice "guardada".</p>
 *
 * <p>"Probar conexión" no guarda nada: se conecta, revisa que sea la base del portal, trae la
 * lista de planteles y comprueba la llave. "Guardar" solo se habilita después de una prueba exitosa,
 * para no dejar el equipo configurado con datos que no funcionan.</p>
 */
final class TarjetaBaseDatosSuite {
    private TarjetaBaseDatosSuite() { }

    static VBox crear() {
        Label titulo = new Label("Base de datos de EYESOFTER Suite");
        titulo.getStyleClass().add("subtitulo-seccion");
        Label descripcion = new Label("Conexión directa a la base del portal (PostgreSQL en Railway). Lo que se registre en este equipo "
                + "se guarda ahí y aparece en el portal web y en la app móvil. Requiere internet.");
        descripcion.setWrapText(true);
        descripcion.getStyleClass().add("etiqueta-subtitulo");

        // Campos secretos: PasswordField muestra puntos en lugar del texto.
        PasswordField direccion = new PasswordField();
        direccion.setPromptText(BaseDatosSuite.estaConfigurada()
                ? "Guardada (escriba una nueva solo si quiere cambiarla)"
                : "postgresql://usuario:contraseña@host:puerto/base");
        direccion.setAccessibleText("Dirección de la base de datos");
        PasswordField llave = new PasswordField();
        llave.setPromptText(AppConfig.CLAVE_DATOS_SUITE.isBlank()
                ? "EYESOFTER_CLAVE_DATOS (32 bytes en Base64)"
                : "Guardada (escriba una nueva solo si quiere cambiarla)");
        llave.setAccessibleText("Llave de cifrado de datos");

        ComboBox<BaseDatosSuite.Plantel> plantel = new ComboBox<>();
        plantel.setPromptText(AppConfig.PLANTEL_ID_SUITE > 0
                ? "Plantel #" + AppConfig.PLANTEL_ID_SUITE + " (pruebe la conexión para cambiarlo)"
                : "Pruebe la conexión para ver los planteles");
        plantel.setMaxWidth(Double.MAX_VALUE);
        plantel.setAccessibleText("Plantel de este equipo");

        GridPane campos = new GridPane();
        campos.setHgap(12);
        campos.setVgap(10);
        campos.addRow(0, new Label("Dirección de la base"), direccion);
        campos.addRow(1, new Label("Llave de cifrado"), llave);
        campos.addRow(2, new Label("Plantel de este equipo"), plantel);
        GridPane.setHgrow(direccion, Priority.ALWAYS);
        GridPane.setHgrow(llave, Priority.ALWAYS);
        GridPane.setHgrow(plantel, Priority.ALWAYS);

        Label estado = new Label(BaseDatosSuite.estaConfigurada()
                ? "Conexión directa configurada" + (AppConfig.PLANTEL_ID_SUITE > 0 ? " (plantel #" + AppConfig.PLANTEL_ID_SUITE + ")." : ", falta elegir el plantel.")
                : "🔒 Sin conexión directa: capture la dirección y la llave, y pruebe la conexión.");
        estado.setWrapText(true);
        estado.getStyleClass().add("etiqueta-kpi");

        Button probar = new Button("Probar conexión");
        probar.getStyleClass().add("boton-secundario");
        Button guardar = new Button("Guardar");
        guardar.getStyleClass().add("boton-primario");
        guardar.setDisable(true);
        Button quitar = new Button("Quitar conexión");
        quitar.getStyleClass().add("boton-secundario");
        quitar.setDisable(!BaseDatosSuite.estaConfigurada());

        // Si el campo está vacío se usa lo que ya estaba guardado (así no hay que volver a escribirlo).
        java.util.function.Supplier<String> direccionUsada = () ->
                direccion.getText().isBlank() ? AppConfig.URL_POSTGRES_SUITE : direccion.getText().trim();
        java.util.function.Supplier<String> llaveUsada = () ->
                llave.getText().isBlank() ? AppConfig.CLAVE_DATOS_SUITE : llave.getText().trim();

        // Cambiar cualquier dato obliga a probar otra vez antes de guardar.
        direccion.textProperty().addListener((o, a, n) -> guardar.setDisable(true));
        llave.textProperty().addListener((o, a, n) -> guardar.setDisable(true));

        probar.setOnAction(e -> {
            probar.setDisable(true);
            guardar.setDisable(true);
            estado.setText("Probando la conexión…");
            String dir = direccionUsada.get();
            String clave = llaveUsada.get();
            // La conexión tarda unos segundos: se hace en otro hilo para no congelar la ventana.
            Thread t = new Thread(() -> {
                BaseDatosSuite.Diagnostico d = BaseDatosSuite.probar(dir, clave);
                Platform.runLater(() -> {
                    probar.setDisable(false);
                    estado.setText((d.conecto() ? "" : "⚠ ") + d.mensaje());
                    if (!d.conecto()) return;
                    plantel.getItems().setAll(d.planteles());
                    d.planteles().stream().filter(p -> p.id() == AppConfig.PLANTEL_ID_SUITE).findFirst()
                            .or(() -> d.planteles().size() == 1 ? d.planteles().stream().findFirst() : java.util.Optional.empty())
                            .ifPresent(plantel::setValue);
                    // Solo se puede guardar si la llave no salió mal.
                    guardar.setDisable(d.mensaje().contains("⚠"));
                });
            }, "probar-postgres");
            t.setDaemon(true);
            t.start();
        });

        guardar.setOnAction(e -> {
            if (plantel.getValue() == null) { estado.setText("⚠ Elija el plantel de este equipo."); return; }
            AppConfig.URL_POSTGRES_SUITE = direccionUsada.get();
            AppConfig.CLAVE_DATOS_SUITE = llaveUsada.get();
            AppConfig.PLANTEL_ID_SUITE = plantel.getValue().id();
            AppConfig.guardar();
            direccion.clear();
            llave.clear();
            direccion.setPromptText("Guardada (escriba una nueva solo si quiere cambiarla)");
            llave.setPromptText("Guardada (escriba una nueva solo si quiere cambiarla)");
            guardar.setDisable(true);
            quitar.setDisable(false);
            estado.setText("✓ Conexión directa guardada. Este equipo trabaja con la base del portal (" + plantel.getValue().nombre() + ").");
        });

        quitar.setOnAction(e -> {
            AppConfig.URL_POSTGRES_SUITE = "";
            AppConfig.CLAVE_DATOS_SUITE = "";
            AppConfig.PLANTEL_ID_SUITE = 0;
            AppConfig.guardar();
            direccion.setPromptText("postgresql://usuario:contraseña@host:puerto/base");
            llave.setPromptText("EYESOFTER_CLAVE_DATOS (32 bytes en Base64)");
            plantel.getItems().clear();
            quitar.setDisable(true);
            guardar.setDisable(true);
            estado.setText("Conexión directa eliminada de este equipo. La contraseña y la llave ya no están guardadas aquí.");
        });

        HBox acciones = new HBox(10, quitar, probar, guardar);
        acciones.setAlignment(Pos.CENTER_RIGHT);

        VBox tarjeta = new VBox(12, titulo, descripcion, new Separator(), campos, acciones, estado);
        tarjeta.getStyleClass().add("tarjeta-admin");
        return tarjeta;
    }
}
