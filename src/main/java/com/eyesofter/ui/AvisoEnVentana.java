package com.eyesofter.ui;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;
import java.util.Optional;

/**
 * Muestra un {@link Alert} como una tarjeta dentro de la misma ventana (con el fondo
 * oscurecido), en lugar de abrir una ventana aparte de Windows.
 *
 * <p>Uso: donde antes se escribía {@code alerta.showAndWait()} ahora se escribe
 * {@code AvisoEnVentana.mostrar(alerta)}. Devuelve lo mismo (el botón elegido), así que
 * el resto del código no cambia. El {@code Alert} solo se usa para leer su tipo, título,
 * mensaje y botones; nunca se abre.</p>
 *
 * <p>Igual que {@code showAndWait()}, este método <b>espera</b> a que la persona elija un
 * botón antes de continuar. Para eso usa un "bucle de eventos anidado" de JavaFX: la
 * interfaz sigue respondiendo (animaciones, clics en la tarjeta) mientras el código que
 * llamó queda en pausa hasta que se presiona un botón.</p>
 *
 * <p>Si no se puede mostrar dentro de la ventana (por ejemplo, el aviso sale encima de un
 * formulario que ya es una ventana aparte, o JavaFX no permite pausar en ese momento), se
 * usa la ventana emergente clásica para no perder el aviso.</p>
 */
public final class AvisoEnVentana {
    private AvisoEnVentana() { }

    public static Optional<ButtonType> mostrar(Alert alerta) {
        Pane raiz = Platform.isFxApplicationThread() ? raizDestino(alerta) : null;
        if (raiz == null || !Platform.canStartNestedEventLoop()) return alerta.showAndWait();

        Scene escena = raiz.getScene();
        Object llaveBucle = new Object();
        ButtonType[] elegido = { null };

        // ---------- Tarjeta ----------
        Label icono = new Label(simbolo(alerta.getAlertType()));
        icono.getStyleClass().addAll("aviso-icono", "aviso-icono-" + alerta.getAlertType().name().toLowerCase());

        Label titulo = new Label(textoTitulo(alerta));
        titulo.getStyleClass().add("aviso-titulo");
        titulo.setWrapText(true);
        HBox encabezado = new HBox(14, icono, titulo);
        encabezado.setAlignment(Pos.CENTER_LEFT);

        VBox tarjeta = new VBox(16, encabezado);
        String mensaje = alerta.getContentText();
        if (mensaje != null && !mensaje.isBlank()) {
            Label texto = new Label(mensaje);
            texto.getStyleClass().add("aviso-mensaje");
            texto.setWrapText(true);
            texto.setMinHeight(Region.USE_PREF_SIZE);   // que el texto largo no se corte con "..."
            tarjeta.getChildren().add(texto);
        }

        // ---------- Botones ----------
        StackPane fondo = new StackPane();
        Runnable[] cerrar = new Runnable[1];
        List<ButtonType> tipos = alerta.getButtonTypes().isEmpty() ? List.of(ButtonType.OK) : alerta.getButtonTypes();
        ButtonType tipoCancelar = null;
        Button botonPrincipal = null;
        HBox filaBotones = new HBox(10);
        filaBotones.setAlignment(Pos.CENTER_RIGHT);
        Region espacio = new Region();
        HBox.setHgrow(espacio, Priority.ALWAYS);
        filaBotones.getChildren().add(espacio);
        for (ButtonType tipo : tipos) {
            Button boton = new Button(tipo.getText());
            ButtonBar.ButtonData dato = tipo.getButtonData();
            boolean esCancelar = dato == ButtonBar.ButtonData.CANCEL_CLOSE || dato == ButtonBar.ButtonData.NO;
            boolean esPrincipal = dato.isDefaultButton() || (tipos.size() == 1);
            boton.getStyleClass().add(esPrincipal ? "aviso-boton-principal" : "aviso-boton-secundario");
            if (esCancelar) tipoCancelar = tipo;
            if (esPrincipal && botonPrincipal == null) botonPrincipal = boton;
            boton.setOnAction(e -> { elegido[0] = tipo; cerrar[0].run(); });
            filaBotones.getChildren().add(boton);
        }
        tarjeta.getChildren().add(filaBotones);
        tarjeta.getStyleClass().add("aviso-tarjeta");
        // El tema oscuro no se pone aquí: la raíz de la ventana ya tiene la clase "tema-oscuro"
        // y el CSS usa ".tema-oscuro .aviso-tarjeta".
        tarjeta.setMaxWidth(480);
        tarjeta.setMaxHeight(Region.USE_PREF_SIZE);

        // ---------- Fondo oscurecido que cubre toda la ventana ----------
        fondo.getChildren().add(tarjeta);
        fondo.getStyleClass().add("aviso-fondo");
        // La hoja de estilos va en cada pantalla (FXML), no en la raíz de la ventana. Como el aviso
        // se cuelga de la raíz, sin esta línea salía "sin estilo": texto encimado sobre la pantalla
        // y botones grises de Windows.
        var hoja = AvisoEnVentana.class.getResource("/css/estilos.css");
        if (hoja != null) fondo.getStylesheets().add(hoja.toExternalForm());
        fondo.setManaged(false);   // no altera el acomodo de la pantalla de abajo
        Runnable ajustar = () -> fondo.resizeRelocate(0, 0, escena.getWidth(), escena.getHeight());
        ajustar.run();
        javafx.beans.value.ChangeListener<Number> alCambiarTamano = (o, a, b) -> ajustar.run();
        escena.widthProperty().addListener(alCambiarTamano);
        escena.heightProperty().addListener(alCambiarTamano);
        fondo.setOnMouseClicked(Event::consume);   // los clics no llegan a la pantalla de abajo

        // Teclado: Enter = botón principal, Esc = cancelar. Las teclas no llegan a la pantalla de abajo.
        final ButtonType cancelar = tipoCancelar != null ? tipoCancelar : (tipos.size() == 1 ? tipos.get(0) : null);
        final Button principal = botonPrincipal;
        EventHandler<KeyEvent> filtroTeclas = e -> {
            if (e.getCode() == KeyCode.ESCAPE && cancelar != null && e.getEventType() == KeyEvent.KEY_PRESSED) { elegido[0] = cancelar; cerrar[0].run(); e.consume(); return; }
            if (e.getCode() == KeyCode.ENTER && e.getEventType() == KeyEvent.KEY_PRESSED) {
                // Enter presiona el botón que tiene el foco (si es de la tarjeta) o el principal.
                if (e.getTarget() instanceof Button b && dentroDe(b, fondo)) b.fire();
                else if (principal != null) principal.fire();
                e.consume();
                return;
            }
            if (!dentroDe(e.getTarget(), fondo)) e.consume();
        };
        escena.addEventFilter(KeyEvent.ANY, filtroTeclas);

        cerrar[0] = () -> {
            escena.removeEventFilter(KeyEvent.ANY, filtroTeclas);
            escena.widthProperty().removeListener(alCambiarTamano);
            escena.heightProperty().removeListener(alCambiarTamano);
            raiz.getChildren().remove(fondo);
            Platform.exitNestedEventLoop(llaveBucle, null);
        };

        Node focoAnterior = escena.getFocusOwner();
        raiz.getChildren().add(fondo);
        if (principal != null) principal.requestFocus();
        animarEntrada(fondo, tarjeta);

        Platform.enterNestedEventLoop(llaveBucle);   // aquí se espera a que se presione un botón

        if (focoAnterior != null && focoAnterior.getScene() == escena) focoAnterior.requestFocus();
        return Optional.ofNullable(elegido[0]);
    }

    /** Elige la ventana donde se dibuja el aviso y devuelve su contenedor raíz. */
    private static Pane raizDestino(Alert alerta) {
        Window ventana = alerta.getOwner();
        if (ventana == null) {
            for (Window w : Window.getWindows()) if (w.isShowing() && w.isFocused()) { ventana = w; break; }
        }
        if (ventana == null) ventana = VentanaPrincipal.principal();
        if (!(ventana instanceof Stage) || !ventana.isShowing() || ventana.getScene() == null) return null;
        Parent raiz = ventana.getScene().getRoot();
        // Los formularios (Dialog) son ventanas pequeñas: ahí se deja la ventana clásica.
        if (!(raiz instanceof Pane pane) || raiz instanceof DialogPane) return null;
        return pane;
    }

    /**
     * Entrada como la de los modales del portal web: el fondo se oscurece poco a poco y la
     * tarjeta aparece subiendo un poco y creciendo del 96 % al 100 % (180 ms, sin rebote).
     */
    private static void animarEntrada(Node fondo, Node tarjeta) {
        javafx.util.Duration t = javafx.util.Duration.millis(180);
        fondo.setOpacity(0);
        tarjeta.setScaleX(0.96);
        tarjeta.setScaleY(0.96);
        tarjeta.setTranslateY(8);
        javafx.animation.FadeTransition fade = new javafx.animation.FadeTransition(t, fondo);
        fade.setToValue(1);
        javafx.animation.ScaleTransition escala = new javafx.animation.ScaleTransition(t, tarjeta);
        escala.setToX(1);
        escala.setToY(1);
        javafx.animation.TranslateTransition subir = new javafx.animation.TranslateTransition(t, tarjeta);
        subir.setToY(0);
        javafx.animation.ParallelTransition todo = new javafx.animation.ParallelTransition(fade, escala, subir);
        todo.setInterpolator(javafx.animation.Interpolator.EASE_OUT);
        todo.play();
    }

    private static boolean dentroDe(Object objetivo, Node contenedor) {
        if (!(objetivo instanceof Node nodo)) return false;
        for (Node n = nodo; n != null; n = n.getParent()) if (n == contenedor) return true;
        return false;
    }

    private static String textoTitulo(Alert alerta) {
        String t = alerta.getHeaderText();
        if (t == null || t.isBlank()) t = alerta.getTitle();
        if (t != null && !t.isBlank()) return t;
        return switch (alerta.getAlertType()) {
            case ERROR -> "Algo salió mal";
            case WARNING -> "Atención";
            case CONFIRMATION -> "Confirmar";
            default -> "Aviso";
        };
    }

    private static String simbolo(Alert.AlertType tipo) {
        return switch (tipo) {
            case ERROR -> "✕";
            case WARNING -> "!";
            case CONFIRMATION -> "?";
            default -> "i";
        };
    }
}
