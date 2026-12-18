# A Simple Island

*Yep, another Dynamic Island — but this one has a Rust core and takes up barely any space.*

A Simple Island es una aplicación para Android inspirada en Dynamic Island. Ofrece una isla interactiva y personalizable para controlar tu música, consultar lo que se está reproduciendo y acceder a funciones útiles sin complicaciones.

Está diseñada para ofrecer una experiencia ligera, compacta y cómoda de utilizar.

---

## Características principales

- **Isla clásica:** interfaz flotante sobre otras aplicaciones.
- **Modo experimental:** isla negra integrada alrededor del recorte de cámara, cuando el dispositivo lo permite.
- **Controles multimedia:** reproducir, pausar, cambiar de canción y controlar el progreso.
- **Reproductor local:** reproduce música almacenada en tu dispositivo.
- **Integración multimedia:** compatibilidad con reproductores externos mediante las sesiones multimedia de Android.
- **Información de reproducción:** carátulas, títulos y metadatos cuando están disponibles.
- **Detección de reproductores:** identificación de aplicaciones multimedia compatibles.
- **Personalización:** temas Claro, Oscuro y AMOLED, además de fondos personalizados.
- **Idiomas:** interfaz disponible en español e inglés.
- **Exclusiones de aplicaciones:** permite seleccionar aplicaciones sobre las que no deseas mostrar la isla.
- **Detección automática de juegos:** función para ocultar la isla durante el uso de juegos y restaurarla al salir; todavía presenta limitaciones conocidas.

La compatibilidad y el comportamiento de algunas funciones dependen del dispositivo, la versión de Android y las modificaciones del fabricante.

## Funciona sin internet

Una parte importante de A Simple Island funciona localmente y no requiere conexión a internet.

### Funciones disponibles sin conexión

- Reproducir música almacenada en el dispositivo.
- Mostrar y utilizar la isla interactiva.
- Cambiar temas y personalizar su apariencia.
- Guardar y utilizar configuraciones locales.
- Consultar y controlar sesiones multimedia compatibles del dispositivo.
- Detectar aplicaciones instaladas mediante información proporcionada por Android.

### Funciones que pueden necesitar internet

Los servicios de música en streaming, como Spotify o YouTube Music, dependen de la conexión y de los requisitos del propio servicio.

**A Simple Island no necesita un servidor en la nube para sus funciones principales.**

Que un reproductor externo pueda controlarse desde la isla no significa que su servicio de música funcione sin internet.

## ¿Por qué Kotlin + Rust?

A Simple Island combina dos tecnologías que se complementan.

### Kotlin

Kotlin se utiliza para la integración principal con Android:

- Interfaz y lógica de la aplicación.
- Gestión de permisos y ciclo de vida.
- Sesiones multimedia y controles de reproducción.
- Superposición flotante.
- Integración con las APIs del sistema.

### Rust

Rust se utiliza en módulos nativos específicos, integrados con Kotlin mediante JNI, para implementar lógica de bajo nivel donde resulta conveniente.

Rust aporta seguridad de memoria y permite mantener una separación entre determinados componentes nativos y la lógica principal de Android.

Esto no significa que toda la aplicación esté escrita en Rust ni que utilizar Rust haga automáticamente más rápida toda la aplicación. Cada tecnología se utiliza donde tiene sentido dentro de la arquitectura.

## Permisos

A Simple Island utiliza permisos de Android para proporcionar determinadas funciones.

| Permiso | Para qué se utiliza |
|---|---|
| Mostrar sobre otras aplicaciones | Mostrar la isla flotante. |
| Acceso a notificaciones / sesiones multimedia | Integrar controles de reproductores compatibles. |
| Acceso de uso | Identificar aplicaciones en primer plano para las funciones de detección. |
| Acceso a música y archivos de audio | Leer y reproducir música local. |
| Notificaciones | Funciones del servicio multimedia cuando Android las requiere. |

Algunos permisos deben concederse manualmente desde los ajustes del dispositivo.

La disponibilidad y el comportamiento de estos permisos pueden variar según la versión de Android y el fabricante.

## Instalación

1. Entra en la sección [Releases](https://github.com/AsisOff/A-Simple-Island/releases).
2. Descarga el archivo APK de la versión que quieras instalar.
3. Abre el APK desde tu dispositivo Android.
4. Si Android lo solicita, autoriza la instalación desde esa fuente.
5. Instala y abre A Simple Island.
6. Concede los permisos necesarios para las funciones que quieras utilizar.
7. Configura el estilo de isla y personaliza su apariencia.
8. **IMPORTANTE** :
Si su android le bloquea la instalacion por que dice que pide permisos excesivos, puede desactivar momentaneamente Google Play Protect por unos momentos, y despues de la instalacion, activarlo

### Actualizar una versión anterior

- Descarga el APK de la nueva versión.
- Instálalo sobre la versión anterior, sin desinstalarla.
- Manteniendo el mismo identificador de aplicación y la misma firma, tus datos y preferencias deberían conservarse.

**No desinstales la aplicación si deseas conservar su configuración.**

## Información técnica

| Propiedad | Valor |
|---|---|
| Nombre | A Simple Island |
| Application ID | `com.aspil` |
| Plataforma | Android |
| Android mínimo | Android 8.0 (API 26) |
| Tecnologías | Kotlin + Rust |
| Estado | Beta |
| Distribución | APK |
| Código fuente | Cerrado |

**En caso de haber alguna actualizacion y se haya agregado una nueva funcionm o pedir otros permisos, etc, se documentara aqui en vez de la app, para que quede limpia**

## Limitaciones conocidas

A Simple Island todavía está en desarrollo.

- La detección automática de juegos continúa siendo poco fiable y requiere mejoras.
- La isla experimental puede presentar diferencias de comportamiento dependiendo del recorte de cámara.
- Las funciones de superposición pueden variar entre fabricantes, especialmente en sistemas como OriginOS, One UI y HyperOS.
- La integración con reproductores externos depende de que estos proporcionen sesiones multimedia compatibles.
- Algunas funciones necesitan permisos específicos para funcionar correctamente.

Los comentarios y reportes de errores reproducibles son bienvenidos.

---

## Una nota del creador

A Simple Island es un proyecto que he desarrollado con mucho esfuerzo, curiosidad y ganas de experimentar.

Lamentablemente, por el momento será de código cerrado, pero taaal vez en un futuro no muy lejano comparta todo el código. 👀

Es un proyecto que todavía tiene mucho por mejorar, así que agradezco a cualquiera que decida probarlo, compartir su experiencia o reportar algún problema.

¡Espero que sea de su agrado y que disfruten A Simple Island!

**— Aspii, creator of A Simple Island.**
