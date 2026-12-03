# NetScan

Escáner de red Wi-Fi tipo Fing: lista los equipos conectados (IP, nombre, MAC si el sistema lo permite, ms)
y escanea puertos comunes de cada uno. Se compila solo con GitHub Actions.

## Cómo usarlo
1. Crea un repositorio en GitHub y sube todo el contenido de esta carpeta (incluida `.github`).
2. Ve a la pestaña **Actions** → "Build APK" (corre solo en cada push, o con *Run workflow*).
3. Al terminar, abre la ejecución y descarga el artefacto **NetScan-apk**. Descomprime e instala el `.apk` en tu celular
   (permite "instalar apps de orígenes desconocidos").
4. Opcional: crea un tag `v1.0` y el APK queda publicado en **Releases**.
