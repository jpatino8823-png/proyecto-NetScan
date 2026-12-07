# NetScan

Escáner de red Wi-Fi tipo Fing para Android. Se compila solo con GitHub Actions y se actualiza solo desde GitHub Releases.

## Funciones
- **Equipos**: descubre los equipos de la red (ping + puertos), con nombre (DNS, NetBIOS, UPnP), fabricante, tipo de
  equipo (router, cámara/NVR, impresora, iPhone, PC…), tiempo de respuesta y puertos abiertos.
  Recuerda los equipos, te deja **renombrarlos** y marca los **🆕 NUEVOS** (intrusos) hasta que toques *Confiar*.
  El primer escaneo deja todo como conocido. Botón para compartir la lista.
- **Herramientas**: Ping, Traceroute, DNS, escáner de puertos (comunes o rango), Wake-on-LAN, fabricante por MAC.
- **Wi-Fi**: señal, velocidad del enlace, banda, canal, DNS, y analizador de redes cercanas con canal recomendado.
- **Velocidad**: IP pública, proveedor, ubicación aproximada, latencia, jitter, descarga y subida (Cloudflare).
- **Ajustes**: actualización automática, escaneo al abrir, olvidar equipos.

## Cómo usarlo
1. Crea un repositorio **público** en GitHub y sube todo el contenido de esta carpeta (incluida `.github` y `app/netscan.jks`).
2. En **Actions** → "Build APK" corre solo en cada push (o con *Run workflow*).
3. Cada ejecución publica una **Release** (`build-N`) con `NetScan.apk`. Descárgalo de **Releases** e instálalo
   (permite "instalar apps de orígenes desconocidos").

## Actualización automática
- Al abrir la app (máx. 1 vez por hora) consulta la última Release del repositorio. Si el número de versión es mayor,
  descarga el APK y se lo entrega a Android, que pide **un toque de confirmación** para instalar.
  En Android 12+ puede instalarse sin confirmar a partir de la segunda actualización (no está garantizado).
- La primera vez Android pide el permiso **Instalar apps desconocidas** para NetScan.
- Para publicar una versión nueva solo haz `git push`: el número de versión sube solo (= número de ejecución de Actions).
- El APK se firma siempre con `app/netscan.jks`. **No lo pierdas ni lo cambies**: si cambia la firma, Android
  rechaza las actualizaciones y hay que desinstalar e instalar de nuevo. (Si el repositorio es privado, la app no
  puede leer las Releases.)

## Límites de Android
- Desde Android 10/11 las apps no pueden leer la **MAC** de otros equipos; por eso a veces aparece "no disponible".
  En ese caso los equipos se recuerdan por IP y el fabricante/tipo se adivina por los puertos.
- Los teléfonos modernos usan MAC aleatoria por red, así que no tienen fabricante real.
- El escaneo cubre la red /24 del teléfono (254 direcciones).

## Prueba de velocidad (pestaña 🚀 Velocidad)
- Prueba varios servidores en orden (Cloudflare, Tele2, CacheFly, OVH): usa el primero que responda.
- Descarga con 4 conexiones y subida con 3 en paralelo; ignora el arranque lento inicial para medir la velocidad real.
- Si algo falla, la pantalla muestra en rojo el servidor y el motivo (sin Internet, sitio bloqueado, hora incorrecta, HTTP 4xx…).
