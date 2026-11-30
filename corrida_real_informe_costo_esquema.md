# Costo de tiempo de generar el esquema (EsquemaVerticalMongoCLI, aplicar=false)

5 corridas de `EsquemaVerticalMongoCLI` con
`corrida_real/02a_esquemaVerticalMongoCLI_aplicar_false.json` contra la base
real `pancreas_ct_tcia` en la i9 (192.168.100.14:27017, ya restaurada a su
estado completo: 18942 documentos, GridFS íntegro) y el log real de 10000
operaciones (`mongod_seed20261127.log`).

## Metodología

El propio flujo del CLI
([EsquemaVerticalMongoCLI.java](../xamana/src/main/java/org/xamana/cli/EsquemaVerticalMongoCLI.java))
ya separa, en llamadas a métodos públicos distintos, las tres etapas:

1. `oBD.listaAtributosMongoDB()` — descubre los 42 atributos + `_id` de la
   colección real.
2. `oBD.crearEquemaVertical(files, dirEstatus)` — lee el log de 10000
   operaciones, calcula costo/afinidad por atributo y sitio
   (`VerticalBD.costoxSitioMongoV3`) y construye el esquema final. **Estas
   tres sub-etapas (lectura del log, cálculo de costos/afinidad,
   construcción del esquema) están bundladas dentro de esta única llamada**
   — `costoxSitioMongoV3` las hace todas en el mismo método interno de
   `VerticalBD.java`, sin puntos de entrada públicos intermedios. Separarlas
   habría requerido modificar la lógica interna de xamana, lo que el pedido
   explícitamente no autorizaba sin confirmación; por lo tanto se reporta
   esta etapa como un solo bloque.
3. `calcularCostos(...)` — método propio del CLI (no de xamana) que
   recalcula costo centralizado/propuesto para el reporte; es trabajo en
   memoria sobre objetos ya poblados, no vuelve a tocar Mongo ni el log.

Para medir sin tocar la lógica de xamana, se instrumentó **temporalmente**
el propio `EsquemaVerticalMongoCLI.java` (el archivo del arnés CLI, no
`VerticalBD.java` ni `bd.java`) con `System.nanoTime()` alrededor de esas
tres llamadas, imprimiendo a stderr. Tras las 5 corridas se revirtió el
archivo (`git checkout --`) y se recompiló — **no quedó ningún cambio de
código, instrumentado ni de otro tipo, en el repositorio** (`git status`
limpio salvo los archivos ya sueltos de corridas anteriores). No se
modificó `VerticalBD.java` ni `bd.java`.

**Limitación honesta**: el cronómetro interno (`System.nanoTime()`) arranca
dentro de `main()`, después de que la JVM ya inició y se construyeron los
objetos `bd`/`AccesoDatosMG` (conexión Mongo); no mide el arranque de la
JVM ni la carga de clases. Esa parte no se midió por separado (no se usó
`time` del proceso externo) — es la razón por la que `TIEMPO_total_main_ns`
(que sí es tiempo de reloj real medido) es la cifra de referencia de este
informe, y no un tiempo de proceso completo de punta a punta.

## Resultado por corrida

| Corrida | listaAtributosMongoDB (ms) | crearEquemaVertical (ms) | calcularCostos (ms) | Total medido (ms) |
|---|---|---|---|---|
| 1 | 4894.86 | 2627.34 | 0.063 | 7536.76 |
| 2 | 4587.33 | 2647.06 | 0.063 | 7242.08 |
| 3 | 4859.26 | 2672.27 | 0.068 | 7539.42 |
| 4 | 4731.76 | 2643.80 | 0.068 | 7385.55 |
| 5 | 5302.41 | 2600.87 | 0.106 | 7914.58 |
| **Promedio** | **4875.12** | **2638.27** | **0.074** | **7523.68** |

(La suma de las tres columnas de etapa no da exactamente el total porque
quedan ~10 ms sueltos entre llamadas — el bucle que asigna `AS_j` por
atributo y la impresión del reporte — despreciable frente a las dos etapas
grandes.)

`listaAtributosMongoDB` (descubrir el esquema real de Mongo, una consulta
de muestra a la colección) domina el tiempo (**64.8%** del total), más que
`crearEquemaVertical` (**35.1%**, que incluye leer las 10000 líneas del log
y calcular toda la matriz de afinidad). El cálculo final de costos para el
reporte es insignificante (<0.001%).

## Determinismo del esquema

Las 5 corridas produjeron una salida estándar **byte a byte idéntica**
(mismo hash MD5 `4854a7655013aabfe8be54869ef87a4c` en las 5), incluidos los
9 fragmentos, sitios, atributos y costos exactos (esquema igual al de la
fase 9: costo centralizado 251691384.0, propuesto 126692408.0, ahorro
49.7%).

## MySQL

Conteo de filas antes y después de las 5 corridas (`xamana.bd`,
`xamana.tabla`, `xamana.fragmento`, `xamana.atributo`):

| Tabla | Antes | Después |
|---|---|---|
| bd | 31 | 31 |
| tabla | 31 | 31 |
| fragmento | 77 | 77 |
| atributo | 105 | 105 |

**Sin cambios** — consistente con `aplicar=false`, que nunca llama a
`oBD.fragmentarVertical(...)` (verificado en el propio código del CLI antes
de correr: la llamada está dentro de un `if (aplicar)` que nunca se
cumplió).

## Nota operativa

El MySQL de XAMPP (`C:\xampp\mysql`) no estaba corriendo al iniciar esta
tarea; se arrancó con `C:\xampp\mysql_start.bat` antes de contar las filas.
Sigue corriendo al cierre de esta tarea.
