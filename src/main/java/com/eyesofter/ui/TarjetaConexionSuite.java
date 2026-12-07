package com.eyesofter.ui;

import com.eyesofter.config.AppConfig;
import com.eyesofter.config.SesionPortal;
import com.eyesofter.sincronizacion.VinculacionAutomatica;
import com.eyesofter.sincronizacion.ClienteSuite;
import com.eyesofter.sincronizacion.ColaSincronizacion;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Tarjeta de Configuración: vinculación con el servidor de EYESOFTER Suite y cola de envíos
 * (C-RFN-02, C-RFNN-03). Instalar el escritorio y entrar con la cuenta local NO da acceso a
 * los datos de la escuela: el equipo debe vincularse en el navegador con una cuenta del
 * portal de Dirección o Enfermería. El operador ve qué tamizajes se enviaron, cuáles
 * esperan reintento y cuáles necesitan una corrección (matrícula).
 */
final class TarjetaConexionSuite {
    private TarjetaConexionSuite() { }

    /** Etiqueta de un campo; minWidth = su ancho natural para que la columna no la aplaste. */
    private static Label etiquetaCampo(String texto) {
        Label etiqueta = new Label(texto);
        etiqueta.getStyleClass().add("etiqueta-kpi");
        etiqueta.setMinWidth(Region.USE_PREF_SIZE);
        return etiqueta;
    }

    static VBox crear() {
        Label titulo = new Label("Conexión con EYESOFTER Suite");
        titulo.getStyleClass().add("subtitulo-seccion");
        Label descripcion = new Label("Al iniciar sesión con una cuenta de Dirección o Enfermería, este equipo se conecta solo a la escuela "
                + "y trae sus alumnos y grupos cada " + com.eyesofter.sincronizacion.DescargaPortal.SEGUNDOS_ENTRE_DESCARGAS
                + " segundos. Lo que se capture aquí se envía al portal al momento; si no hay internet, se guarda y se reenvía solo.");
        descripcion.setWrapText(true);
        descripcion.getStyleClass().add("etiqueta-subtitulo");

        TextField url = new TextField(AppConfig.URL_API_SUITE);
        url.setPromptText("https://servidor-de-eyesofter.up.railway.app");
        url.setAccessibleText("Dirección del servidor");
        TextField equipo = new TextField(AppConfig.NOMBRE_EQUIPO);
        equipo.setAccessibleText("Nombre de este equipo");
        GridPane campos = new GridPane();
        campos.setHgap(12);
        campos.setVgap(10);
        // Mismo estilo que el resto de Configuración: etiqueta pequeña en mayúsculas y campo redondeado.
        url.getStyleClass().add("campo-texto");
        equipo.getStyleClass().add("campo-texto");
        campos.addRow(0, etiquetaCampo("Dirección del servidor"), url);
        campos.addRow(1, etiquetaCampo("Nombre de este equipo"), equipo);
        GridPane.setHgrow(url, Priority.ALWAYS);
        GridPane.setHgrow(equipo, Priority.ALWAYS);

        // Estado de la vinculación: sin vincular, este equipo NO puede ver ni buscar datos de la escuela.
        Label vinculo = new Label();
        vinculo.setWrapText(true);
        vinculo.getStyleClass().add("etiqueta-kpi");
        Label codigo = new Label();
        codigo.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 26px; -fx-font-weight: bold;");
        codigo.setVisible(false);
        codigo.setManaged(false);
        Runnable pintarVinculo = () -> vinculo.setText(pasos(null));
        pintarVinculo.run();

        Label estado = new Label(ColaSincronizacion.getUltimoResultado());
        estado.setWrapText(true);
        estado.getStyleClass().add("etiqueta-subtitulo");

        TableView<ColaSincronizacion.Envio> tabla = new TableView<>();
        tabla.setPrefHeight(220);
        tabla.setPlaceholder(new Label("Aún no hay tamizajes enviados desde este equipo."));
        tabla.getColumns().add(columna("Folio", e -> e.folio(), 150));
        tabla.getColumns().add(columna("Alumno", e -> e.nombre().isBlank() ? e.curp() : e.nombre(), 220));
        tabla.getColumns().add(columna("Estado", e -> switch (e.estado()) {
            case ENVIADO -> "✓ Enviado" + (e.casoFolio() != null ? " · " + e.casoFolio() : "");
            case PENDIENTE -> "⟳ Pendiente (" + e.intentos() + " intento(s))";
            case REQUIERE_ATENCION -> "⚠ Requiere atención";
        }, 220));
        tabla.getColumns().add(columna("Detalle", e -> e.ultimoError() == null ? "" : e.ultimoError(), 380));
        tabla.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        Button probar = new Button("Comprobar conexión");
        probar.getStyleClass().add("boton-secundario");
        probar.setTooltip(new Tooltip("Revisa que el servidor responda y que este equipo siga conectado a la escuela. No cambia nada."));
        boolean conSesion = !SesionPortal.token().isBlank();
        Button conectarSesion = new Button("Conectar con mi cuenta");
        conectarSesion.getStyleClass().add("boton-primario");
        conectarSesion.setTooltip(new Tooltip("Conecta este equipo a tu escuela usando la cuenta con la que iniciaste sesión. No abre el navegador."));
        // Solo como respaldo: si por algo el equipo no quedó conectado al entrar, se puede reintentar aquí.
        boolean mostrarConectar = conSesion && AppConfig.TOKEN_EQUIPO.isBlank();
        conectarSesion.setVisible(mostrarConectar);
        conectarSesion.setManaged(mostrarConectar);
        Button vincular = new Button(conSesion ? "Conectar con otra cuenta…" : "Conectar con una cuenta del portal…");
        vincular.getStyleClass().add(conSesion ? "boton-secundario" : "boton-primario");
        vincular.setTooltip(new Tooltip("Abre el navegador con un código: alguien de Dirección o Enfermería inicia sesión y autoriza este equipo."));
        Button desvincular = new Button("Desconectar este equipo");
        desvincular.getStyleClass().add("boton-secundario");
        desvincular.setTooltip(new Tooltip("Este equipo deja de ver datos de la escuela. Los resultados nuevos se guardan aquí hasta volver a conectarlo."));
        desvincular.setDisable(AppConfig.TOKEN_EQUIPO.isBlank());
        // La conexión es automática con la sesión: ya no se muestran los botones para vincular con
        // otra cuenta (navegador + código) ni para desconectar el equipo a mano.
        vincular.setVisible(false); vincular.setManaged(false);
        desvincular.setVisible(false); desvincular.setManaged(false);
        Button reintentar = new Button("Reenviar pendientes ahora");
        reintentar.getStyleClass().add("boton-secundario");
        reintentar.setTooltip(new Tooltip("Vuelve a intentar enviar al portal los resultados que no se pudieron enviar."));
        Button matricula = new Button("Corregir matrícula del seleccionado");
        matricula.getStyleClass().add("boton-secundario");
        matricula.disableProperty().bind(tabla.getSelectionModel().selectedItemProperty().isNull());
        // Fase 4: manda al portal las evaluaciones que se hicieron antes de tener conexión.
        Button anteriores = new Button("Enviar tamizajes anteriores");
        anteriores.getStyleClass().add("boton-secundario");

        Runnable refrescar = () -> {
            Thread t = new Thread(() -> {
                var lista = ColaSincronizacion.listar(100);
                int pend = ColaSincronizacion.contar(ColaSincronizacion.Estado.PENDIENTE);
                int aten = ColaSincronizacion.contar(ColaSincronizacion.Estado.REQUIERE_ATENCION);
                int env = ColaSincronizacion.contar(ColaSincronizacion.Estado.ENVIADO);
                Platform.runLater(() -> {
                    tabla.getItems().setAll(lista);
                    estado.setText(String.format("Enviados: %d · Pendientes: %d · Requieren atención: %d.  %s", env, pend, aten, ColaSincronizacion.getUltimoResultado()));
                });
            }, "cola-ui");
            t.setDaemon(true);
            t.start();
        };

        vincular.setOnAction(e -> {
            String error = ClienteSuite.validarUrl(url.getText());
            if (error != null) { estado.setText("⚠ " + error); return; }
            String nuevaUrl = url.getText().trim();
            if (!nuevaUrl.equals(AppConfig.URL_API_SUITE)) {
                // El token pertenece al servidor que lo emitió: nunca se manda a otro.
                AppConfig.TOKEN_EQUIPO = "";
                AppConfig.VINCULADO_POR = "";
                desvincular.setDisable(true);
                pintarVinculo.run();
            }
            AppConfig.URL_API_SUITE = nuevaUrl;
            AppConfig.NOMBRE_EQUIPO = equipo.getText().isBlank() ? "Equipo de escritorio" : equipo.getText().trim();
            AppConfig.guardar();
            vincular.setDisable(true);
            estado.setText("Pidiendo un código al servidor…");
            Thread t = new Thread(() -> esperarVinculacion(estado, codigo, vincular, desvincular, pintarVinculo, refrescar), "vincular-equipo");
            t.setDaemon(true);
            t.start();
        });
        conectarSesion.setOnAction(e -> {
            conectarSesion.setDisable(true);
            estado.setText("Conectando este equipo con tu cuenta…");
            String token = SesionPortal.token();
            Thread t = new Thread(() -> {
                var v = VinculacionAutomatica.asegurar(token);
                Platform.runLater(() -> {
                    conectarSesion.setDisable(false);
                    pintarVinculo.run();
                    desvincular.setDisable(AppConfig.TOKEN_EQUIPO.isBlank());
                    estado.setText(v.mensaje().isBlank() ? "✓ Este equipo ya estaba conectado" + (AppConfig.VINCULADO_POR.isBlank() ? "." : " con " + AppConfig.VINCULADO_POR + ".")
                            : (v.vinculado() ? "✓ " : "⚠ ") + v.mensaje());
                    refrescar.run();
                });
            }, "conectar-sesion");
            t.setDaemon(true);
            t.start();
        });
        desvincular.setOnAction(e -> {
            AppConfig.TOKEN_EQUIPO = "";
            AppConfig.VINCULADO_POR = "";
            AppConfig.guardar();
            desvincular.setDisable(true);
            pintarVinculo.run();
            estado.setText("Equipo desconectado. Los tamizajes se guardan aquí hasta que se vuelva a vincular. "
                    + "Para retirar el acceso desde el servidor, cambie la contraseña de la cuenta que lo autorizó.");
        });
        probar.setOnAction(e -> {
            String error = ClienteSuite.validarUrl(url.getText());
            if (error != null) { estado.setText("⚠ " + error); return; }
            String anterior = AppConfig.URL_API_SUITE;
            AppConfig.URL_API_SUITE = url.getText().trim();
            estado.setText("Probando…");
            Thread t = new Thread(() -> {
                ClienteSuite.Respuesta r = ClienteSuite.salud();
                AppConfig.URL_API_SUITE = anterior;
                Platform.runLater(() -> {
                    if (r.exito()) {
                        var j = r.json();
                        String base = "✓ Servidor en línea" + (j.has("version") ? " (versión " + j.get("version").getAsString() + ")" : "");
                        if (AppConfig.TOKEN_EQUIPO.isBlank()) { vinculo.setText(pasos(true)); estado.setText(base + ". Falta conectar este equipo a la escuela (paso 3)."); return; }
                        Thread v = new Thread(() -> {
                            ClienteSuite.Respuesta eq = ClienteSuite.equipo();
                            Platform.runLater(() -> {
                                vinculo.setText(pasos(true));
                                estado.setText(base + (eq.exito()
                                    ? ". ✓ Equipo conectado a la escuela (autorizado por " + eq.json().get("usuario").getAsString() + ")." + escuelas(eq)
                                    : ClienteSuite.equipoNoVinculado(eq) ? ". ⚠ La conexión del equipo ya no es válida (se cambió la contraseña o se desactivó la cuenta que lo autorizó): vuelva a conectarlo." : ". ⚠ " + eq.mensajeError()));
                            });
                        }, "probar-equipo");
                        v.setDaemon(true);
                        v.start();
                    } else {
                        vinculo.setText(pasos(false));
                        estado.setText("⚠ No se pudo conectar con el servidor: " + r.mensajeError());
                    }
                });
            }, "probar-suite");
            t.setDaemon(true);
            t.start();
        });
        reintentar.setOnAction(e -> { ColaSincronizacion.reintentarTodo(); estado.setText("Reintentando…"); refrescar.run(); });
        anteriores.setOnAction(e -> {
            anteriores.setDisable(true);
            estado.setText("Buscando evaluaciones que nunca se enviaron…");
            // En un hilo aparte para no congelar la pantalla mientras se lee el historial.
            Thread t = new Thread(() -> {
                int n = ColaSincronizacion.encolarAnteriores();
                Platform.runLater(() -> {
                    anteriores.setDisable(false);
                    estado.setText(n == 0 ? "No hay evaluaciones anteriores pendientes de enviar."
                            : "Se agregaron " + n + " evaluación(es) anteriores a la cola. Se enviarán en unos segundos.");
                    refrescar.run();
                });
            }, "encolar-anteriores");
            t.setDaemon(true);
            t.start();
        });
        matricula.setOnAction(e -> {
            var sel = tabla.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            DialogoMatricula.pedir(tabla.getScene().getWindow(), sel.curp(), sel.nombre()).ifPresent(m -> refrescar.run());
        });

        HBox acciones = new HBox(10, probar, desvincular, vincular, conectarSesion);
        acciones.setAlignment(Pos.CENTER_RIGHT);
        HBox accionesCola = new HBox(10, reintentar, anteriores, matricula);
        accionesCola.setAlignment(Pos.CENTER_LEFT);
        Label tituloCola = new Label("Envíos al portal");
        tituloCola.getStyleClass().add("etiqueta-kpi");

        VBox tarjeta = new VBox(12, titulo, descripcion, new Separator(), vinculo, campos, acciones, codigo, estado, tituloCola, tabla, accionesCola);
        tarjeta.getStyleClass().add("tarjeta-admin");
        refrescar.run();
        return tarjeta;
    }

    /** "Escuela «X»: 120 alumnos en el portal." según GET /api/escritorio/equipo (vacío con un servidor anterior). */
    private static String escuelas(ClienteSuite.Respuesta eq) {
        var j = eq.json();
        if (!j.has("escuelas")) return "";
        var lista = com.eyesofter.sincronizacion.DiagnosticoPortal.escuelas(j);
        if (lista.isEmpty()) return "\n⚠ Esa cuenta no tiene escuela asignada en el portal: Dirección debe asignársela en la web (Usuarios → Editar).";
        StringBuilder sb = new StringBuilder();
        for (var e : lista)
            sb.append("\n").append(e.alumnos() > 0 ? "✓ " : "⚠ ").append("Escuela «").append(e.nombre()).append("»: ")
              .append(e.alumnos()).append(e.alumnos() == 1 ? " alumno" : " alumnos").append(" en el portal")
              .append(e.alumnos() > 0 ? ". Se ven en «Portal en vivo»." : " (por eso «Portal en vivo» no muestra grupos).");
        return sb.toString();
    }

    /** Los 3 pasos para trabajar con datos de la escuela, con su estado. servidor: null = sin comprobar. */
    static String pasos(Boolean servidor) {
        SesionPortal.Cuenta c = SesionPortal.actual();
        String paso1 = servidor == null ? "• 1. Servidor: pulse «Comprobar conexión»" : servidor ? "✓ 1. Servidor en línea" : "✗ 1. Servidor sin respuesta (¿hay internet?)";
        String paso2 = c == null ? "✗ 2. Sesión: entró con un usuario local del equipo; cierre sesión y entre con su correo del portal"
                : SesionPortal.token().isBlank() ? "• 2. Sesión: " + c.correo() + " (sin conexión; los datos en línea no están disponibles)"
                : "✓ 2. Sesión abierta: " + c.correo() + " (" + c.rolVisible() + ")";
        String paso3 = AppConfig.TOKEN_EQUIPO.isBlank()
                ? "✗ 3. Equipo sin conectar a la escuela: pulse «" + (c != null && !SesionPortal.token().isBlank() ? "Conectar con mi cuenta" : "Conectar con una cuenta del portal…") + "»"
                : "✓ 3. Equipo conectado a la escuela" + (AppConfig.VINCULADO_POR.isBlank() ? "" : " (autorizado por " + AppConfig.VINCULADO_POR + ")");
        return paso1 + "\n" + paso2 + "\n" + paso3;
    }

    /**
     * Pide un código, abre el navegador en la página de autorización y espera a que alguien
     * de Dirección o Enfermería inicie sesión y apruebe. Corre en un hilo aparte.
     */
    private static void esperarVinculacion(Label estado, Label codigo, Button vincular, Button desvincular, Runnable pintarVinculo, Runnable refrescar) {
        try {
            ClienteSuite.Vinculacion v = ClienteSuite.iniciarVinculacion(AppConfig.NOMBRE_EQUIPO);
            boolean abierto = abrirNavegador(v.url());
            Platform.runLater(() -> {
                codigo.setText(v.codigo());
                codigo.setVisible(true);
                codigo.setManaged(true);
                estado.setText((abierto ? "Se abrió el navegador. " : "Abra en el navegador: " + v.url() + "\n")
                        + "Inicie sesión con una cuenta de Dirección o Enfermería del portal y confirme que ve este mismo código. Esperando autorización…");
            });
            long limite = System.currentTimeMillis() + v.expiraEnSegundos() * 1000;
            while (System.currentTimeMillis() < limite) {
                Thread.sleep(Math.max(2, v.intervaloSegundos()) * 1000L);
                ClienteSuite.Respuesta r = ClienteSuite.consultarVinculacion(v.solicitud());
                if (r.codigo() == 202 || r.codigo() == 0) continue; // pendiente, o sin red por un momento
                if (r.exito() && r.json().has("token")) {
                    var j = r.json();
                    AppConfig.TOKEN_EQUIPO = j.get("token").getAsString();
                    AppConfig.VINCULADO_POR = j.has("usuario") ? j.get("usuario").getAsString() : "";
                    AppConfig.guardar();
                    ColaSincronizacion.reintentarTodo();
                    Platform.runLater(() -> {
                        pintarVinculo.run();
                        estado.setText("✓ Equipo vinculado. Enviando lo pendiente…");
                        desvincular.setDisable(false);
                        refrescar.run();
                    });
                    return;
                }
                String error = r.mensajeError();
                Platform.runLater(() -> estado.setText("⚠ " + error));
                return;
            }
            Platform.runLater(() -> estado.setText("⚠ El código venció sin que nadie lo autorizara. Pulse «Conectar con otra cuenta…» otra vez."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Platform.runLater(() -> estado.setText("⚠ No se pudo iniciar la vinculación: " + msg));
        } finally {
            Platform.runLater(() -> {
                vincular.setDisable(false);
                codigo.setVisible(false);
                codigo.setManaged(false);
            });
        }
    }

    static boolean abrirNavegador(String url) {
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
                return true;
            }
        } catch (Exception ignorada) { }
        try {
            if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
                return true;
            }
        } catch (Exception ignorada) { }
        return false;
    }

    private static TableColumn<ColaSincronizacion.Envio, String> columna(String titulo,
            java.util.function.Function<ColaSincronizacion.Envio, String> valor, double ancho) {
        TableColumn<ColaSincronizacion.Envio, String> c = new TableColumn<>(titulo);
        c.setCellValueFactory(d -> new SimpleStringProperty(valor.apply(d.getValue())));
        c.setPrefWidth(ancho);
        return c;
    }
}
