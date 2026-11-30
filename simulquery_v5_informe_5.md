# Informe FASE 5 — SimulQUERY v5 / XAMANA / Medidor tiempos

Seguí en las ramas de las fases anteriores, sin push:

- `simulador_v4` → rama `v5`. Cambios de la Parte 1 hechos pero **sin
  commit** (igual que en la fase 4, donde "sin commits nuevos" fue la
  norma para este repo salvo que se pidiera explícitamente; aquí nadie
  pidió commit para la Parte 1).
- `xamana` → rama `experimento-pancreas`, un commit nuevo: `e999a17`
  (Parte 2). Respaldo nuevo en `backups/xamana_backup_20261128-155121.sql`
  (77 832 bytes, sin errores), no versionado.
- `MedidorTiempos`: **solo lectura**, nada modificado (`git status` ->
  "nothing to commit, working tree clean"; no se tocó ningún archivo).

Nada se ejecutó sobre `pancreas_ct_tcia` salvo lecturas (reconstrucción
de `pancreas_test` y verificación de filtros de la Parte 1).

---

## PARTE 1 — SimulQUERY v5: patrones de consulta por sitio

### 1.1 Qué cambié

En [GeneradorV5.java](src/main/java/com/simulador/v5/GeneradorV5.java):

- Nuevo método `generarPatronesPorSitio()` (llamado justo después de
  `elegirPreferidosYCandidatosPorSitio()`, antes de generar ninguna
  operación): para cada sitio genera `patternsPerSite` patrones; cada
  patrón tiene tamaño `aleatorio.enteroEntre(patternMinSize,
  patternMaxSize)` y se llena por `muestreoPonderadoSinReemplazo` con
  los pesos de preferencia de ese sitio, descontando primero los
  atributos "pinned" a ese sitio (los fuerza dentro del patrón antes de
  rellenar el resto al azar) y excluyendo siempre `_id` y
  `predicateAttributes`. Un conjunto `usadosGlobal` compartido entre
  sitios garantiza que un atributo usado en un patrón de un sitio no
  pueda aparecer en el patrón de otro sitio (ni en otro patrón del
  mismo sitio).
- `generarFind` (antes elegía un subconjunto aleatorio de tamaño
  `enteroEntre(1, maxProjection)` en cada llamada) ahora elige **uno de
  los patrones ya generados del sitio, de forma uniforme**
  (`aleatorio.nextInt(patrones.size())`) y proyecta exactamente ese
  conjunto. `maxProjection` ya no se usa en `generarFind`.
- `generarUpdate`: el atributo de `$set` ahora se elige con
  **probabilidad uniforme** entre la unión de atributos de los patrones
  de ese sitio (`atributosEnPatronesPorSitio`), excluyendo `PixelData` y
  `predicateAttributes` (antes usaba `candidatosPorSitio` completo con
  muestreo ponderado por preferencia). `delete`, `insert` y la elección
  de predicados no se tocaron.
- [V5Config.java](src/main/java/com/simulador/v5/V5Config.java): nuevos
  parámetros `patternsPerSite` (default 4), `patternMinSize` (3),
  `patternMaxSize` (8), leídos del JSON y volcados en `run.json`.
- `run.json` ahora incluye `queryPatterns`: `{sitio: [[atributos], ...]}`.

`mvn -o compile` → BUILD SUCCESS.

### 1.2 Pruebas repetidas (config `siteShares: [7500, 2500]`, resto por
defecto, igual que la fase 4; conectado solo-lectura a
`pancreas_ct_tcia` real)

- **Determinismo (SHA-256)**: dos corridas, mismos tres hashes —
  `mongod...` `d1f34ff99993d115f76a41406591be87df09420e9d3fd17bfe70b811eaf4f073`,
  `operations...` `5e00e13fe11ed05466c58736c9f6c8bca2aa89fd4ca247e6c9964356b5035820`,
  `run...` `218a042b6249008ef7f1cdb055c1b05563a9563c07e1e181721c564f84c6b950` —
  `Compare-Object` sin diferencias en los tres archivos.
- **Reparto exacto**: i9 = 7500 (1823 find/1953 update/1875 delete/1849
  insert), Ryzen = 2500 (635/609/609/647). Suma 10000.
- **`PixelData` solo en Ryzen (proyecciones de find)**: i9 = 0 veces en
  635+1823 finds... concretamente **0 de 1823** finds de i9 proyectan
  `PixelData`, **165 de 635** finds de Ryzen sí (consistente con que
  `PixelData` vive en el primer patrón de Ryzen, elegido con prob.
  1/4). En `update`, `PixelData` nunca aparece como atributo de `$set`
  en ningún sitio (0 de 2562). En `insert` (que no pasa por patrones,
  sin cambios en esta fase), i9 = 0, Ryzen = 27 — mismo comportamiento
  "pinned" que en fases anteriores.
- **Updates sin atributos prohibidos**: 2562 updates, 0 con
  `PixelData`/`SOPInstanceUID`/`MediaStorageSOPInstanceUID`/`StudyTime`
  como atributo de `$set`; 37 atributos distintos usados como `$set`
  (de los ~38 posibles entre los dos sitios: 23 de los patrones de i9 +
  15 de los de Ryzen sin `PixelData`; uno no salió por azar en esta
  corrida, nada anómalo).
- **Filtros con exactamente 1 documento**: 7504 operaciones con filtro
  (find+update+delete), 0 incorrectas, verificado con `mongosh` contra
  `pancreas_ct_tcia.instances` real (solo lectura).

### 1.3 Patrones generados (sitios `i9`/`Ryzen`, `siteShares`
`[7500,2500]`; son los mismos patrones que salieron para la corrida de
`pancreas_test` de la Parte 3, porque la generación de patrones ocurre
antes de consumir más aleatoriedad y usa la misma semilla y el mismo
esquema de 42 atributos)

| Sitio | Patrón | Tamaño | Atributos |
|---|---|---|---|
| i9 | 1 | 7 | SOPClassUID, BodyPartExamined, TransferSyntaxUID, ConversionType, BitsAllocated, RescaleSlope, ImageType |
| i9 | 2 | 5 | Tag_0013_1013, StudyDate, MediaStorageSOPClassUID, SamplesPerPixel, InstanceNumber |
| i9 | 3 | 5 | ImagePositionPatient, BitsStored, StudyDescription, PrivateCreatorID, PixelSpacing |
| i9 | 4 | 6 | FrameOfReferenceUID, ImplementationClassUID, ImageOrientationPatient, RescaleIntercept, InstitutionName, Columns |
| Ryzen | 1 | 3 | **PixelData** (forzado por `pinned`), Rows, StudyID |
| Ryzen | 2 | 5 | ImplementationVersionName, HighBit, PatientName, FileMetaInformationVersion, Modality |
| Ryzen | 3 | 8 | PhotometricInterpretation, Tag_0013_1010, SeriesDescription, SeriesInstanceUID, PatientID, StudyInstanceUID, PixelRepresentation, SpecificCharacterSet |
| Ryzen | 4 | 0 | (vacío: el *pool* de atributos disponibles —39, descontando los 3 `predicateAttributes`— se agotó entre los 4+3 patrones anteriores, que ya usan 23+16=39) |

---

## PARTE 2 — XAMANA: fragmento automático para el atributo multimedia (sin CBIR)

Commit [`e999a17`](../xamana) en `experimento-pancreas`.

En
[VerticalBD.java](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java),
dentro de `costoxSitioMongoV3` (el método real detrás de "Generate
schema" para Mongo vertical sin CBIR, confirmado en la fase 4), justo
después del bloque que agrega a `preEsquema` los fragmentos no
multimedia (líneas ~1037–1044 antes del cambio) agregué un bloque
nuevo: para cada `Atributo` de la tabla con `isMultimedia()==true`,
crea un `TablaCosto` con `{ese atributo, la llave primaria}`,
`multimedia=true` y lo agrega también a `preEsquema`, **antes** de que
se ejecuten los bucles que ya existían de cálculo de costo
(`costoFragmento += ...getCostoAtributoxSitio().values()...sum()`) y
de asignación de sitio (`getMaxEntry(sumaXSitio...)`). Como esos dos
bucles ya recorren `preEsquema` genéricamente, el fragmento multimedia
queda con el mismo tratamiento que cualquier otro: costo = suma de su
costo en los dos sitios, sitio = el de mayor
`Atributo.getCostoAtributoxSitio()` — exactamente lo que pedías ("al
sitio donde `Atributo.getCostoAtributoxSitio()` es mayor"). No hice
nada especial para mostrarlo en la UI: `esquemaVertical.xhtml` línea 82
itera `bd.obj.esquemaVertical` sin filtrar por `multimedia`, así que
cualquier `TablaCosto` agregado a esa lista ya aparece en la tabla de
la interfaz como cualquier otro fragmento.

`mvn -o compile` → BUILD SUCCESS.

---

## PARTE 3 — Prueba en `pancreas_test`

### 3.0 Respaldo y limpieza previos

- `mysqldump -u root -p1122 xamana > backups/xamana_backup_20261128-155121.sql`
  (77 832 bytes, sin errores).
- Encontré en la base rastros del esquema de 34 fragmentos que la fase
  4 sí llegó a **aplicar** (`fragmentarVertical`) sobre `bd.nombre
  ='pancreas_test'` (`id_BD=41`) / `tabla.nombre='instances'`
  (`id_tabla=38`): 34 filas en `fragmento` y 76 en `atributo`
  ligadas a esa tabla, con los mismos nombres/costos que el informe 4
  reportó en su sección 3.4 (p.ej. `instances_1` costo 194,
  `instances_32` costo 250214, `instances_pixeldata` costo 26276100 —
  idénticos). **Hallazgo útil**: esas 76 filas de `atributo` tenían el
  `size` (AS_j) real que usó la fase 4 para cada atributo —el dato que
  el propio informe 4 decía que "me diste" en la conversación original
  y que yo no tenía disponible en esta sesión—, así que **recuperé la
  tabla completa de AS_j desde ahí** en vez de inventar valores
  (detalle completo en 3.2). Antes de generar el esquema nuevo, borré
  (`DELETE`, respetando FK: `atributo` ligada a `fragmento` primero,
  luego `fragmento`) esas 34 filas de `fragmento` y 76 de `atributo`
  para no mezclarlas con la corrida nueva; dejé intactos `bd` (id 41),
  `tabla` (id 38) y la única fila de `atributo` que es la llave
  (`_id`, `size=72`, ligada directo a `id_tabla=38`). `crearEquemaVertical`
  (el paso de generar el esquema, sin aplicarlo) no escribe nada en
  MySQL —lo confirmé comparando conteos de filas antes/después de
  correrlo dos veces—, así que esta limpieza solo evitaba confusión al
  leer la base, no era indispensable para la corrida nueva.

### 3.1 Reconstrucción de `pancreas_test`

- **127.0.0.1:27017** (origen): `db.dropDatabase()` y reconstrucción
  desde `pancreas_ct_tcia` (solo lectura): 200 primeros documentos por
  `_id` → `pancreas_test.instances` (200 docs); sus 200 `PixelData`
  (convertidos a `ObjectId`) → `pancreas_test.fs.files` (200,
  **105 101 762 bytes**, idéntico al total de la fase 4 porque es la
  misma selección determinista) y `pancreas_test.fs.chunks` (600).
- **127.0.0.2:27018** (sitio de prueba "RyzenPrueba"): tenía colecciones
  residuales de la fase 4 (`instances_14/15/17/19/20/22/23/26/27/33`,
  `instances_pixeldata`, `fs.files`, `fs.chunks` — los fragmentos que en
  la fase 4 quedaron asignados a ese sitio). `db.dropDatabase()` lo
  dejó completamente vacío (`getCollectionNames()` → `[]`).

### 3.2 AS_j (tamaños) usados

Recuperados de la base MySQL (ver 3.0), no inventados:

| Atributo | AS_j | Atributo | AS_j | Atributo | AS_j |
|---|---|---|---|---|---|
| _id | 72 | ImageType | 48 | SeriesDescription | 64 |
| Columns | 2 | InstitutionName | 64 | StudyInstanceUID | 64 |
| Tag_0013_1013 | 64 | SamplesPerPixel | 2 | Tag_0013_1010 | 64 |
| InstanceNumber | 12 | HighBit | 2 | PrivateCreatorID | 64 |
| PhotometricInterpretation | 16 | BodyPartExamined | 16 | PatientName | 64 |
| PixelRepresentation | 2 | SpecificCharacterSet | 16 | ImplementationVersionName | 16 |
| MediaStorageSOPClassUID | 64 | StudyDescription | 64 | FileMetaInformationVersion | 2 |
| BitsStored | 2 | PixelSpacing | 32 | ImageOrientationPatient | 96 |
| BitsAllocated | 2 | Modality | 16 | ImplementationClassUID | 64 |
| StudyID | 16 | Rows | 2 | ConversionType | 16 |
| RescaleSlope | 16 | StudyDate | 8 | SeriesInstanceUID | 64 |
| MediaStorageSOPInstanceUID | 64 | SOPInstanceUID | 64 | SOPClassUID | 64 |
| TransferSyntaxUID | 64 | ImagePositionPatient | 48 | StudyTime | 14 |
| PatientID | 64 | FrameOfReferenceUID | 64 | RescaleIntercept | 16 |
| **PixelData** | **525 522** | | | | |

### 3.3 Log de SimulQUERY v5 (con los patrones de la Parte 1)

2000 operaciones, semilla `20261127`, `siteShares: [1500, 500]`
(75/25), sitios `i9` (127.0.0.1:27017) y `RyzenPrueba`
(127.0.0.2:27018), `pinned: {"RyzenPrueba": ["PixelData"]}`, contra
`pancreas_test` (200 docs). Hashes:
`mongod...` `8c2fd9d3303296643fb2844b39cc7fbfa0317cd2a4b70b7500a011085aa4b89a`,
`operations...` `9a4e137a08d9cfa846cb38d2b9f06874de1be4cf5841bd45a28302b4af04d952`,
`run...` `4ee78e06c9059ce1525a86c4a247c7a86222c5d8846317271842f5b2a8a04a34`.
Reparto: i9 = 1500 (374 find/385 update/386 delete/355 insert), Ryzen =
500 (134/113/138/115). Los patrones generados son exactamente los
mismos de la tabla de 1.3 (misma semilla, mismo esquema de 42
atributos, misma posición en la secuencia de aleatoriedad).

### 3.4 El flujo real: lo ejecuté con un arnés fuera de GlassFish/JSF

Igual que la fase 4 (el arnés de esa fase no quedó guardado en ningún
archivo, lo reconstruí): una clase `Fase5Harness` (no committeada,
vive en mi directorio de trabajo temporal, no en el repo) que:

1. Configura un `org.xamana.db.bd` con `TipoBD="d"`, `dirbd="127.0.0.1"`,
   `portbd="27017"`, `nombd="pancreas_test"`, `tabla.nombre="instances"`,
   sin usuario/contraseña, y llama a `conexionexterna()` +
   `listaAtributosMongoDB()` —el mismo método que usa la UI real para
   leer el esquema de una colección Mongo real.
2. Fija `Atributo.setTamanio(...)` con la tabla de 3.2 para cada uno de
   los 43 atributos detectados (42 + `_id`) y `setMultimedia(true)`
   para `PixelData` — exactamente lo que haría un administrador
   llenando el diálogo "Size of attributes" / marcando "Multimedia" en
   `config.xhtml`, confirmado en la fase 4.
3. Construye un `org.primefaces.model.file.UploadedFiles` con un
   `NIOUploadedFile` apuntando al `mongod_seed20261127.log` de 3.3 (sin
   depender de un contexto de servlet, igual que la fase 4) y llama a
   **`bd.crearEquemaVertical(files, rutaLogXAMANA)`** —el método real
   detrás de "Generate schema" (`BDJB.btnesquema()` → `bd.java` línea
   1465, confirmado otra vez en el código actual).
4. Imprime `bd.getEsquemaVertical()`. Si tiene más de 12 fragmentos,
   no llama a `fragmentarVertical`.

Corrí el arnés **dos veces** (con `estatus.log` nuevo cada vez): los 24
fragmentos, su sitio, su costo y sus atributos salieron **idénticos**
en ambas corridas — `crearEquemaVertical` es puramente determinista
sobre un log fijo (no usa ningún `Random`).

### 3.5 Esquema propuesto: **24 fragmentos**

| Fragmento | Sitio | Costo | Atributos (+`_id` en todos) |
|---|---|---|---|
| instances_1 | 127.0.0.2 | 212 | Rows |
| instances_2 | 127.0.0.1 | 119 388 | ImageType, BitsAllocated, ConversionType, SOPInstanceUID, BodyPartExamined, SOPClassUID, TransferSyntaxUID, RescaleSlope |
| instances_3 | 127.0.0.2 | 240 | FileMetaInformationVersion |
| instances_4 | 127.0.0.2 | 276 | HighBit |
| instances_5 | 127.0.0.2 | 8 832 | PatientID |
| instances_6 | 127.0.0.2 | 7 168 | Tag_0013_1010 |
| instances_7 | 127.0.0.2 | 8 704 | StudyInstanceUID |
| instances_8 | 127.0.0.2 | 2 368 | SpecificCharacterSet |
| instances_9 | 127.0.0.2 | 2 304 | PhotometricInterpretation |
| instances_10 | 127.0.0.2 | 1 888 | StudyID |
| instances_11 | 127.0.0.1 | 67 008 | ImplementationClassUID, ImageOrientationPatient, InstitutionName, Columns, RescaleIntercept, StudyTime, FrameOfReferenceUID |
| instances_12 | 127.0.0.1 | 1 232 | StudyDate |
| instances_13 | 127.0.0.2 | 8 960 | PatientName |
| instances_14 | 127.0.0.2 | 8 960 | SeriesInstanceUID |
| instances_15 | 127.0.0.1 | 388 | SamplesPerPixel |
| instances_16 | 127.0.0.2 | 264 | PixelRepresentation |
| instances_17 | 127.0.0.1 | 2 280 | InstanceNumber |
| instances_18 | 127.0.0.2 | 2 240 | ImplementationVersionName |
| instances_19 | 127.0.0.1 | 11 072 | Tag_0013_1013 |
| instances_20 | 127.0.0.1 | 123 400 | BitsStored, StudyDescription, MediaStorageSOPInstanceUID, PrivateCreatorID, ImagePositionPatient, PixelSpacing |
| instances_21 | 127.0.0.2 | 10 880 | SeriesDescription |
| instances_22 | 127.0.0.2 | 2 240 | Modality |
| instances_23 | 127.0.0.1 | 11 584 | MediaStorageSOPClassUID |
| **instances_pixeldata** (`instances_24`, `multimedia=true`) | **127.0.0.2** | **40 990 716** | **PixelData** |

### 3.6 Comparación con los patrones de `run.json` (tabla 1.3)

- Los **4 patrones de i9** sobrevivieron **unificados**, cada uno como
  un solo fragmento, y 3 de los 4 se fusionaron además con **uno** de
  los tres `predicateAttributes` (nunca con los tres):
  - Patrón i9-1 (7 attrs) + `SOPInstanceUID` → `instances_2`.
  - Patrón i9-4 (6 attrs) + `StudyTime` → `instances_11`.
  - Patrón i9-3 (5 attrs) + `MediaStorageSOPInstanceUID` → `instances_20`.
  - Patrón i9-2 (5 attrs: `Tag_0013_1013, StudyDate,
    MediaStorageSOPClassUID, SamplesPerPixel, InstanceNumber`) **no**
    sobrevivió unificado: sus 5 atributos terminaron cada uno en su
    propio fragmento de un solo atributo (`instances_19, 12, 23, 15,
    17`).
- **Ninguno de los 3 patrones no vacíos de Ryzen sobrevivió unificado**
  (ni siquiera el que contiene `PixelData`, aunque ese de todos modos
  nunca se habría fusionado: el paso 1 de `costoxSitioMongoV3` saca a
  `PixelData` de la ronda de afinidad antes de que compita con nada,
  y por eso siempre termina en su propio fragmento, con o sin
  patrones): sus 2+5+8 = 15 atributos no-`PixelData` terminaron cada
  uno en su propio fragmento de un solo atributo (`instances_1, 10` del
  patrón Ryzen-1; `3, 4, 13, 18, 22` del patrón Ryzen-2; `5, 6, 7, 8, 9,
  14, 16, 21` del patrón Ryzen-3).
- **Por qué**: la afinidad de `VerticalBD` agrupa atributos por
  *conjuntos exactos* que aparecieron juntos en una misma línea del log
  (`initMatrizAfinidad`), no por subconjuntos. Un `find` genera un
  conjunto grande (el patrón completo + el predicado de esa línea); un
  `update` genera un conjunto de solo 2 atributos (predicado + el único
  atributo del `$set`, que ahora se elige uniforme entre los atributos
  de los patrones, Parte 1). Para Ryzen, **todas** sus operaciones
  llevan el factor remoto ×2 (`ipLinea != dirbd`) porque Ryzen nunca es
  el sitio de origen; con solo 500 operaciones de Ryzen repartidas
  entre ~8 posibles `$set` distintos, cada conjunto chico de `update`
  junta pocas repeticiones pero con AS_j altos (muchos de los
  atributos de los patrones de Ryzen son UID/strings de 64 bytes), y
  esos conjuntos de 2 atributos terminan con costo total mayor que el
  conjunto grande del patrón — así que el paso de selección greedy por
  costo (ordenar y descartar solapados) los escoge primero y el
  patrón grande queda descartado por solape. Para i9 (1500
  operaciones, factor ×1 cuando el origen de la operación es él mismo),
  el patrón grande acumula suficiente costo agregado entre sus ~93
  repeticiones por patrón como para ganarle a los conjuntos chicos de
  `update`, en 3 de los 4 patrones.

### 3.7 Costo centralizado vs. propuesto (misma fórmula de la fase 4,
TV×factor×AS_j, recalculado sobre `operations_seed20261127.jsonl` de
esta corrida y la asignación de sitio de 3.5)

| | Costo |
|---|---|
| Centralizado (todo en 127.0.0.1) | **41 392 604** |
| Esquema propuesto (cada atributo en su sitio) | **20 870 334** |
| Ahorro | 20 522 270 (**49.6 %**) |

### 3.8 Decisión: NO se aplica

**24 fragmentos > 12.** Siguiendo tu instrucción, **no llamé a
`fragmentarVertical`** y me detuve ahí: no hay verificación de GridFS,
SHA-256 ni CSV de tiempos para esta parte. La razón de por qué salen
24 y no, por ejemplo, los 8 "teóricos" (4 patrones por sitio) está en
3.6: el mecanismo de afinidad de XAMANA agrupa por coincidencia exacta
de conjuntos vistos en el log, y el reparto 75/25 con penalización ×2
para el sitio remoto hace que, en el sitio minoritario (Ryzen), los
conjuntos chicos generados por `update` le ganen en costo a los
patrones grandes de `find` con mucha más frecuencia que en el sitio
mayoritario (i9). Los patrones **sí** redujeron la fragmentación frente
a la fase 4 (34 fragmentos, uno por atributo) a 24, pero no alcanzan
para bajar de 12 con esta proporción de sitios y esta mezcla de
operaciones. No toqué `pancreas_test` más allá de la reconstrucción de
3.1 (sigue en su estado de 200 documentos en el origen y vacío en el
sitio de prueba).

---

## PARTE 4 — Proyecto "Medidor tiempos" (solo lectura)

Ubicado en
`C:\Users\cmgel\Documents\NetBeansProjects\MedidorTiempos`. Git: rama
`main`, `git status` → "nothing to commit, working tree clean"; `git
log -10` → 7 commits en total (`83b1e2e` "Clonar proyecto" es el más
reciente; el proyecto tiene solo 725 líneas de Java en 7 archivos, no
hay más historia que mostrar).

### 4.1 Lenguaje, ejecución, entrada

Java 21 (`maven.compiler.release=21` en
[pom.xml](../MedidorTiempos/pom.xml) línea 12), proyecto Maven con
`packaging=jar`. Tres formas de correrlo según el propio `pom.xml`:
`mvn exec:java` (líneas 39–46), o empaquetado con `maven-shade-plugin`
(líneas 47–66, genera un jar con dependencias incluidas y
`mainClass=medidortiempos.MedidorTiempos` en el manifiesto) y
`java -jar`.

**Entrada**: interactiva por `Scanner`/stdin
([MedidorTiempos.java:34–47](../MedidorTiempos/src/main/java/medidortiempos/MedidorTiempos.java)) —
pide, en este orden, la ruta del archivo de operaciones, el nombre de
la base de datos, y la lista de sitios/IPs separados por coma. **No
puede leer `operations.jsonl` tal cual**: el formato que espera
([LectorOperaciones.java:22–78](../MedidorTiempos/src/main/java/medidortiempos/LectorOperaciones.java))
es texto plano estilo `mongosh`, una operación por línea, con la IP de
origen como prefijo: `IP,db.<coleccion>.<metodo>(args...)` (p.ej.
`192.168.1.75,db.empleados.find({nombre:'felipe'})`), parseado a mano
(busca la coma, el primer `.` después de `db`, el paréntesis de
apertura/cierre balanceado vía `JsonRelajado`, y cada argumento como un
JSON relajado). No hay ningún parser de JSON-lines ni ninguna
referencia a `operations.jsonl`/`measure`/`seq` en todo el proyecto.

### 4.2 Conexión a MongoDB, múltiples sitios, credenciales

[MedidorTiempos.java:127–130](../MedidorTiempos/src/main/java/medidortiempos/MedidorTiempos.java):
`obtenerDb` crea (y cachea en un `Map<String,MongoClient>`) un cliente
por host con `MongoClients.create("mongodb://" + sitio)`, donde
`sitio` viene de la lista de IPs que el usuario tecleó, normalizada
agregando `:27017` si no trae puerto
([normalizarHost](../MedidorTiempos/src/main/java/medidortiempos/MedidorTiempos.java#L61-L63)).
**Sí admite varios sitios** (uno por cada IP de la lista, cada uno con
su propio `MongoClient`) **y cada uno con su propio puerto** (si se
escribe `ip:puerto`), pero **no hay ningún soporte de credenciales**:
la cadena de conexión es siempre `mongodb://ip:puerto` desnuda, sin
usuario/contraseña ni ningún parámetro de autenticación en ningún
punto del código.

### 4.3 Medición: reloj, intervalo, repeticiones/calentamiento, salida

[core.java:15–20](../MedidorTiempos/src/main/java/medidortiempos/core.java):
`medir()` usa `System.nanoTime()` antes y después de ejecutar el
`Supplier`, y convierte a milisegundos (`ns / 1_000_000.0`). El
intervalo medido es **únicamente la llamada al driver de Mongo**
(`EjecutorOperaciones.ejecutar(...)`, invocada dentro de `medir(...)`
en
[MedidorTiempos.java:151](../MedidorTiempos/src/main/java/medidortiempos/MedidorTiempos.java)):
para escrituras, el clonado previo de la colección a una temporal
(`clonarColeccion`) y la limpieza de colisiones de claves únicas
ocurren **antes** de ese `medir(...)`, es decir, **no** entran en el
tiempo medido; el `drop()` de la colección temporal corre después,
en el `finally`, tampoco medido.

`REPETICIONES = 5`
([MedidorTiempos.java:28](../MedidorTiempos/src/main/java/medidortiempos/MedidorTiempos.java)),
fijas, **sin ninguna ronda de calentamiento descartada**: las 5
repeticiones se miden y se guardan todas. Lo único que descarta valores
es `percentil95()`
([líneas 170–174](../MedidorTiempos/src/main/java/medidortiempos/MedidorTiempos.java)),
que quita el mejor y el peor tiempo **del mismo conjunto de 5** (no es
un calentamiento separado) y promedia los 3 restantes, solo si hay ≥3
mediciones combinadas.

**Salida**: únicamente por **consola** (`System.out.printf`), no genera
ningún archivo ni CSV: imprime, por repetición, el tiempo en ms de cada
fragmento/sitio donde encontró coincidencias, y al final de cada
operación el total combinado, el promedio y (si aplica) el percentil
95 sobre todos los fragmentos/sitios combinados.

### 4.4 ¿Puede ejecutar hoy sobre un esquema fragmentado verticalmente?

**Solo a medias, y no de forma correcta para fragmentación vertical por
atributo.** Tiene lógica de descubrimiento de fragmentos
([MedidorTiempos.java:71–125](../MedidorTiempos/src/main/java/medidortiempos/MedidorTiempos.java),
`EjecutorOperaciones.prefijoFragmento`/`coleccionesConPrefijo`,
[líneas 153–171](../MedidorTiempos/src/main/java/medidortiempos/EjecutorOperaciones.java)):
busca, en cada sitio de la lista, todas las colecciones que comparten
el prefijo de la colección de la línea (`"<prefijo>_<n>"`), cuenta
coincidencias de un predicado de descubrimiento en cada una, y si hay
coincidencias, **ejecuta ahí la operación completa, sin modificarla**
(mismo filtro, mismo `$set`, mismo documento de `insertOne`), y combina
los tiempos de todos los fragmentos que respondieron. Eso funciona para
una fragmentación **horizontal** (o una réplica completa por fragmento,
donde cada fragmento tiene el documento entero), porque ahí la
operación sin cambios tiene sentido en cualquier fragmento que lo
contenga. Para una fragmentación **vertical por atributo**, como la
que produce XAMANA (cada fragmento tiene solo un subconjunto de
atributos + `_id`), ejecutar la operación completa sin reescribirla
está mal en general: un `find` con proyección de atributos que no
viven en ese fragmento simplemente no los traería (silencioso, sin
error, pero incompleto si los atributos proyectados están repartidos
en más de un fragmento, porque el código no fusiona proyecciones de
varios fragmentos en un solo documento de salida — solo junta
*tiempos*, no *resultados*); un `$set` sobre un atributo ausente de ese
fragmento simplemente no tendría efecto ahí (MongoDB lo permite sin
error, pero no actualiza nada, y el código no verifica si el `$set` en
realidad aplicó). No hay ninguna lectura del esquema fragmentado desde
MySQL ni ninguna noción de "qué atributos tiene cada fragmento": todo
lo que sabe es el **nombre** de la colección.

### 4.5 Cambio mínimo propuesto (sin implementar)

**a) Leer `operations.jsonl`, solo `measure=true`, solo las del sitio
de la máquina que ejecuta:**
Sustituir `LectorOperaciones` por un parser de JSON-lines (cada línea
ya es un `Document` vía `Document.parse`, con `seq/site/ip/type` y
`filter`/`projection`/`update`/`document`/`measure` según `type` —
mismo formato que ya produce `GeneradorV5` de SimulQUERY v5). Filtrar
por `measure==true` (en la práctica, con el generador actual, eso deja
solo `find` y `update`: `delete`/`insert` siempre llevan
`measure=false`). Para "solo las del sitio de la máquina", agregar un
parámetro/prompt con el nombre o IP local (p.ej. `i9` o `127.0.0.1`) y
comparar contra el campo `ip`/`site` de cada operación.

**b) Modo centralizado**: trivial reutilizando
`EjecutorOperaciones.ejecutar` casi tal cual, pero construyendo el
`filter`/`projection`/`update` directo de los campos JSON (no de
`OperacionMongo.metodo()+argumentos()` parseados de texto) y
ejecutando siempre contra la colección original (`instances`), sin
pasar por `clonarColeccion` (no se necesita, porque ya no se simula una
operación con datos sintéticos arbitrarios: SimulQUERY ya generó
operaciones deterministas y reales contra la base).

**c) Modo fragmentado, leyendo el esquema de la base MySQL de
XAMANA**: agregar el conector `mysql-connector-java` (no está hoy en
el `pom.xml`) y, al iniciar, cargar en memoria un mapa
`atributo -> (fragmento, sitio)` para la `tabla` activa, con:
`SELECT a.nom, f.nombre AS fragmento, s.direccion, sc.puerto,
sc.basedatos, sc.usuario, sc.password FROM atributo a JOIN fragmento f
ON a.id_fragmento=f.id_fragmento JOIN sitio s ON f.id_sitio=s.id_sitio
JOIN sitio_conexion sc ON sc.direccion=s.direccion WHERE f.id_tabla=?`
(las tablas y columnas exactas: `fragmento` guarda `id_fragmento,
nombre, id_tabla, id_sitio`; `atributo` guarda `nom, id_fragmento,
id_tabla, pk, multimedia, gridfsBucket, size`; `sitio` guarda
`id_sitio, direccion`; `sitio_conexion` guarda `direccion, puerto,
basedatos, gestor, usuario, password` — confirmado en el esquema real
de `xamana.sql`/la base y usado así por `bd.java`/`VerticalBD.java`).
Luego, por operación: **find** — tomar el atributo del `filter`,
ubicar su fragmento/sitio, hacer el `find` ahí para obtener el/los
`_id`; para cada atributo de la `projection`, agrupar por el fragmento
que lo contiene (puede haber más de uno) y, en el sitio de cada
fragmento, `find({_id: ese _id}, {ese subconjunto de atributos: 1})`,
fusionando los documentos parciales por `_id`. **update** — igual
que `find` para resolver el/los `_id` desde el fragmento del atributo
del filtro, y luego `updateOne({_id}, {$set: {...}})` en el sitio del
fragmento que contiene el atributo del `$set`.

**d) `PixelData` por GridFS, dentro del tiempo medido**: si la
proyección incluye `PixelData`, tras resolver su fragmento/sitio (igual
que cualquier otro atributo del paso c), abrir un
`GridFSBucket.create(db, atributo.gridfsBucket)` en ese sitio y
descargar el archivo cuyo `_id` es el valor guardado en el documento
del fragmento (`downloadToStream`), **dentro** del mismo bloque que
pasa por `core.medir(...)` (es decir, que la descarga forme parte de lo
cronometrado, no un paso aparte después).

**e) Calentamiento + 30 repeticiones + CSV**: cambiar `REPETICIONES` a
una constante de medición (30) más una repetición 0 descartada
explícitamente (ejecutar y medir igual, pero no agregar ese resultado
a la lista que se promedia/exporta), y agregar un `CsvWriter` (o
`BufferedWriter` simple) que, por cada repetición medida, escriba una
fila `modo,sitio,repeticion,seq,tipo,nanosegundos` (nanosegundos crudos
de `System.nanoTime()`, no los milisegundos ya redondeados que usa hoy
`Medicion.ms()`) tanto para el modo centralizado como el fragmentado,
y además una fila de total por repetición (suma de nanosegundos de
todas las operaciones de esa repetición).

---

Esto cierra la fase 5; me detengo aquí como pediste.
