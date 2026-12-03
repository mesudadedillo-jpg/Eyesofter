# Recursos visuales de EYESOFTER

Esta carpeta contiene los recursos gráficos reutilizables de la aplicación. El logo y el ícono
son los MISMOS del portal web y de la app móvil (repositorio eyesofterweb):

| Archivo | Qué es | De dónde sale |
|---|---|---|
| `eye-logo.png` | Logo completo (ojo + "EYESOFTER"), fondo transparente. Pantallas de carga y acceso. | `EyesofterWeb/wwwroot/img/logo-eyesofter.png` |
| `eye-logo-claro.png` | El mismo logo en color claro (#E3EDFC) para el tema oscuro; lo aplica `estilos.css` con `-fx-image`. | Generado a partir de `eye-logo.png` |
| `eye-icono.png` | Ícono de la ventana (512 × 512): ojo dentro de una mira, fondo marino. | Dibujo de `EyesofterWeb/wwwroot/favicon.svg` |
| `eyesofter.ico` | El mismo ícono en 16, 24, 32, 48, 64, 128 y 256 px. Lo usa `EMPAQUETAR_EYESOFTER.ps1`. | Igual que el anterior |
| `logo-eyesofter.svg` | El ícono en vector, para documentos o para generar otros tamaños. | Copia de `favicon.svg` |
| `eye.jpeg` | Logo anterior. Ya no lo usa ninguna pantalla; se conserva como referencia. | — |

Si el logo cambia en el portal, copia aquí los archivos nuevos con estos mismos nombres.

- Las imágenes de Ishihara se conservan en `resources/ishihara/` porque forman parte del material clínico del tamizaje.

Para nuevos recursos use nombres descriptivos y minúsculas, por ejemplo `miniatura-paciente.png` o `icono-camara.svg`.
