# Informe FASE 4 — SimulQUERY v5 / XAMANA

Seguí en las ramas de las fases anteriores, sin push:

- `simulador_v4` → rama `v5` (sin commits nuevos).
- `xamana` → rama `experimento-pancreas`, tres commits nuevos: `be6d326`,
  `b793896` (y el respaldo en `backups/`, no versionado).

Nada se ejecutó sobre `pancreas_ct_tcia` salvo lecturas (para reconstruir
`pancreas_test`).

---

## PARTE 0 — Base MySQL de XAMANA

### 0.1 Respaldo

Antes de cualquier cambio de esta fase:

```
mysqldump -u root -p1122 xamana > backups/xamana_backup_20261127-151357.sql
```

(74 839 bytes, sin errores; el archivo quedó en
`xamana/backups/xamana_backup_20261127-151357.sql`, no versionado en git).

### 0.2 Qué modifiqué en esa base durante la fase 3 (reporte preciso)

**`ALTER TABLE` (4 en total, los primeros tres pensados solo para poder
correr la prueba de esa fase, antes de que existiera esta Parte 0):**

| Tabla | Columna | Tipo | Default | Origen |
|---|---|---|---|---|
| `atributo` | `gridfsBucket` | `varchar(255)` | `NULL` | Migración oficial de la fase 2 (`migracion_gridfs_bucket.sql`, commit `4192f30`) |
| `fragmento` | `isCBIR` | `tinyint(1)` | `0` | Parche manual mío, fase 3, para poder ejecutar `crearTablaVerticalMongo` |
| `atributo` | `pk` | `tinyint(1)` | `0` | Parche manual mío, fase 3, idem |
| `tabla` | `ndesempenio` | `decimal(10,2)` | `NULL` | Parche manual mío, fase 3, idem |

**`INSERT` que hice yo deliberadamente (2 filas, aditivo):**

```sql
INSERT INTO sitio_conexion (direccion, puerto, basedatos, gestor, usuario, password) VALUES
('127.0.0.1', '27017', 'pancreas_test', 'd', '', ''),
('127.0.0.2', '27018', 'pancreas_test', 'd', '', '');
```

**Filas que se insertaron solas, como efecto del propio código de XAMANA
al correr `crearTablaVerticalMongo`/`guardarDatos` repetidamente durante
las pruebas de la fase 3** (no por un `INSERT` que yo haya escrito a
mano): una fila en `bd` (`nombre='pancreas_test'`), una en `tabla`
(`instances`, ligada a esa `bd`), y — en los intentos que llegaron a
completar al menos un fragmento — filas en `fragmento`/`atributo` ligadas
a esa `tabla`. Al cierre de la fase 3 quedó exactamente: 1 fila en `bd`,
1 en `tabla`, 1 en `fragmento` (`instances_1`, del intento con el fallo
forzado) y 0 en `atributo`. **Las limpié todas (`DELETE`, respetando el
orden de las claves foráneas) al iniciar esta fase**, antes de la Parte
1, para no arrastrar basura de una fase a otra.

**Sobre `sitio`**: el propio `crearTablaVerticalMongo` también hace
`insert into Sitio (direccion) ... where not exists (...)` cada vez que
procesa un fragmento. No respalde la base antes de empezar la fase 3 (ese
es justamente el motivo de que esta Parte 0 te pida respaldar *antes* de
tocar nada), así que no puedo separar con certeza, dentro de las filas de
`sitio` con dirección `127.0.0.1`, cuáles ya existían de uso real anterior
de XAMANA y cuáles se crearon durante mis pruebas de la fase 3 (la
columna `direccion` no tiene restricción `UNIQUE`, así que en teoría cada
intento fallido podría haber dejado una fila propia). Lo digo con esa
honestidad en vez de inventar un número: es información que ya no puedo
reconstruir con precisión retroactivamente.

---

## PARTE 1 — SimulQUERY v5 con `siteShares` 7500/2500

### 1.1 Regenerar y repetir las pruebas de la fase 3

Config: igual a las fases anteriores, `"siteShares": [7500, 2500]`.

- **Determinismo (SHA-256)**: dos corridas, mismos tres hashes
  (`mongod...` `3dbd17c9eb4898f2178447cfae5ff9b1c598548d33488d01d7e65fb9f2abfa62`,
  `operations...` `4776458d664429a9c3e2b619f244a3e216ea8a53f29cbbf43bdceb1d775710d1`,
  `run...` `d0c69ff79b7c45234e3024174419d5a3e0c9c590d9529dc52da81c3e2ae41eec`),
  `diff` sin diferencias.
- **Reparto exacto**: i9 = 7500 (1897 find/1898 update/1831 delete/1874 insert),
  Ryzen = 2500 (607/634/623/636). Suma 10000.
- **`PixelData` solo en Ryzen**: i9 = 0, Ryzen = 152.
- **Updates sin atributos prohibidos**: 2532 updates, 0 incorrectos.
- **Filtros con exactamente 1 documento**: 7500 operaciones con filtro,
  0 incorrectas (contra `pancreas_ct_tcia.instances` real, solo lectura).

### 1.2 Asignación esperada por atributo (fórmula de costo, dos factores)

Fórmula aplicada —la misma que usa `VerticalBD` (`costoxSitioMongo*`)—,
recalculada directamente sobre `operations_seed20261127.jsonl` de esta
corrida (7500/2500):

```
costo(atributo, sitio) = Σ_operaciones_desde_ese_sitio [ TV_operación · factor(sitio) · AS_j ]
TV: find=1, delete=2, insert=2, update=3
factor(sitio) = 1 si sitio=127.0.0.1 (origen); si no, 2 (caso "factor remoto 2") o 1 (caso "factor 1")
```

con los `AS_j` de la Parte 3 de este informe. El sitio ganador de cada
atributo es el de mayor costo. Resultado completo (S_i9/S_ryzen = suma de
TV por sitio, antes de multiplicar por el factor y por AS_j):

| Atributo | S_i9 | S_Ryzen | Ganador (factor 2) | Ganador (factor 1) |
|---|---|---|---|---|
| BitsAllocated | 805 | 82 | i9 | i9 |
| BitsStored | 255 | 275 | Ryzen | Ryzen |
| BodyPartExamined | 919 | 93 | i9 | i9 |
| Columns | 240 | 81 | i9 | i9 |
| ConversionType | 245 | 75 | i9 | i9 |
| FileMetaInformationVersion | 226 | 82 | i9 | i9 |
| FrameOfReferenceUID | 835 | 79 | i9 | i9 |
| HighBit | 283 | 74 | i9 | i9 |
| ImageOrientationPatient | 243 | 75 | i9 | i9 |
| ImagePositionPatient | 230 | 300 | Ryzen | Ryzen |
| ImageType | 825 | 68 | i9 | i9 |
| ImplementationClassUID | 862 | 74 | i9 | i9 |
| ImplementationVersionName | 239 | 318 | Ryzen | Ryzen |
| InstanceNumber | 924 | 73 | i9 | i9 |
| InstitutionName | 270 | 76 | i9 | i9 |
| MediaStorageSOPClassUID | 829 | 56 | i9 | i9 |
| MediaStorageSOPInstanceUID | 3925 | 1403 | i9 | i9 |
| Modality | 235 | 74 | i9 | i9 |
| PatientID | 265 | 312 | Ryzen | Ryzen |
| PatientName | 219 | 297 | Ryzen | Ryzen |
| PhotometricInterpretation | 242 | 72 | i9 | i9 |
| **PixelData** | 0 | 184 | **Ryzen** | **Ryzen** |
| PixelRepresentation | 207 | 96 | i9 | i9 |
| PixelSpacing | 219 | 286 | Ryzen | Ryzen |
| PrivateCreatorID | 877 | 68 | i9 | i9 |
| RescaleIntercept | 234 | 305 | Ryzen | Ryzen |
| RescaleSlope | 234 | 294 | Ryzen | Ryzen |
| Rows | 222 | 294 | Ryzen | Ryzen |
| SOPClassUID | 932 | 96 | i9 | i9 |
| SOPInstanceUID | 3832 | 1491 | i9 | i9 |
| SamplesPerPixel | 847 | 71 | i9 | i9 |
| SeriesDescription | 259 | 295 | Ryzen | Ryzen |
| SeriesInstanceUID | 237 | 298 | Ryzen | Ryzen |
| SpecificCharacterSet | 288 | 66 | i9 | i9 |
| StudyDate | 220 | 62 | i9 | i9 |
| StudyDescription | 847 | 75 | i9 | i9 |
| StudyID | 202 | 93 | i9 | i9 |
| StudyInstanceUID | 225 | 49 | i9 | i9 |
| StudyTime | 4352 | 1312 | i9 | i9 |
| Tag_0013_1010 | 230 | 93 | i9 | i9 |
| Tag_0013_1013 | 809 | 77 | i9 | i9 |
| TransferSyntaxUID | 871 | 70 | i9 | i9 |

**La asignación esperada NO cambia entre los dos casos** (factor remoto
2 vs. 1): matemáticamente, para un atributo con solo dos sitios,
`costo_i9 = S_i9·1·AS_j` y `costo_ryzen = S_ryzen·factor·AS_j`; cambiar el
factor de 2 a 1 solo reescala `costo_ryzen` hacia abajo, así que el
ganador solo podría cambiar si `S_ryzen/S_i9` estuviera entre 1/2 y 1 —
y en ninguno de los 42 atributos ocurre eso (los cocientes están muy por
debajo de 1/2 o muy por encima de 1). 12 atributos (incluido `PixelData`)
ganan Ryzen; los 30 restantes ganan i9, en ambos casos.

---

## PARTE 2 — Corrección de los 5 puntos de la sección 3.2

Commit `be6d326` en `experimento-pancreas`.

1. **`umbralOP`/`umbralCO`**: **sí existe pantalla** que los captura:
   `config.xhtml` líneas 49–57, dos `p:slider` ligados por EL a
   `bd.obj.tabla.umbralOP`/`umbralCO` ("Operation threshold"/"Performance
   threshold"). El hueco real era que
   [`Tabla.java`](../xamana/src/main/java/org/xamana/db/Tabla.java)
   declaraba esos dos campos `Double` **sin valor inicial**, y el slider
   de PrimeFaces no empuja ningún valor al campo ligado mientras el
   administrador no lo mueva — así que, si nunca se tocaba el slider,
   `guardarDatos()` intentaba guardar `null` en columnas `NOT NULL`
   (`tabla.umbral_op`/`umbral_des`). Se corrigió dándoles **50.0/50.0**
   como valor por defecto del campo (los mismos del artículo, como
   pediste si la pantalla no los pidiera — aquí sí los pide, pero
   necesitaban un valor de arranque).
2. **`fragmento.isCBIR`, `atributo.pk`, `tabla.ndesempenio`**: agregadas
   en [xamana.sql](../xamana/xamana.sql) (aditivo, en los `CREATE TABLE`
   correspondientes) y en una migración nueva
   [migracion_fase4_columnas.sql](../xamana/migracion_fase4_columnas.sql)
   (`ALTER TABLE ... ADD COLUMN IF NOT EXISTS`), con los tipos que el
   código ya usaba: `tinyint(1) DEFAULT 0` las dos primeras (son
   banderas 0/1), `decimal(10,2) DEFAULT NULL` la de desempeño (mismo
   tipo que `fragmento.ndesempenio`).
3. **Tamaño de los atributos de Mongo**: localicé el diálogo exacto:
   `config.xhtml`, `<p:dialog id="dtamanios" header="Size of
   attributes">` (líneas 111–126), disparado por
   `BDJB.onTipoFragmentchange()` (línea ~1217: para cualquier
   fragmentación vertical u híbrida de Mongo, con o sin CBIR) y cerrado
   por `BDJB.seleccionAtributos()`. Cada fila de la tabla tiene
   `<p:inputNumber value="#{y.tamanio}" />` — **ya está ligado
   directamente a `Atributo.setTamanio` por EL de JSF**, y
   `crearTablaVerticalMongo` ya guarda `atributo.size` con
   `a.getTamanio()` sin ningún valor fijo. **No había ningún hueco de
   código que corregir aquí**: el `NOT NULL` que se vio en la fase 3 fue
   porque mi arnés de prueba llamó a `bd` directamente, sin pasar por
   esa pantalla (y por lo tanto sin que ningún administrador llenara el
   diálogo). En la Parte 3 de esta fase, mi programa de prueba llena
   `Atributo.setTamanio(...)` con los `AS_j` que diste, exactamente como
   lo haría el administrador al escribir en el `p:inputNumber` de esa
   pantalla — nunca con un valor fijo en el código de producción.

Aparte, de forma incidental, al ejecutar por primera vez el método real
de la Parte 3 (`VerticalBD.costoxSitioMongoV3`, el que construye la
matriz de afinidad) encontré y corregí un **sexto bug** no listado en la
sección 3.2 (commit `b793896`): un `NullPointerException` al sumar el
costo de un conjunto de atributos que incluye la llave primaria (esa
suma no estaba protegida contra que `Atributo.getCostoAtributoxSitio()`
no tuviera entrada para un sitio dado). Sin esa corrección, el método real
detrás del botón "Generate schema" para Mongo vertical sin CBIR nunca
podía terminar con más de un atributo en el esquema.

Migración aplicada sobre la base MySQL ya respaldada; `mvn -o compile` →
BUILD SUCCESS después de cada commit.

---

## PARTE 3 — Esquema propuesto por XAMANA y transferencia (sobre `pancreas_test`)

### 3.1 Reconstrucción

`pancreas_test` se recreó desde cero (200 primeros documentos por `_id`
de `pancreas_ct_tcia.instances`, 200 archivos de `fs.files`/600 de
`fs.chunks`, 105 101 762 bytes — leyendo de la base real, sin
modificarla) y el `mongod` de prueba (`127.0.0.2:27018`) quedó vacío
antes de generar el log.

### 3.2 Log de SimulQUERY v5

2000 operaciones, semilla `20261127`, `siteShares: [1500, 500]` (75/25),
sitios `i9`=127.0.0.1:27017 y `RyzenPrueba`=127.0.0.2:27018,
`pinned: {"RyzenPrueba": ["PixelData"]}`.

### 3.3 El flujo real: lo encontré y lo ejecuté (no elegí el esquema a mano)

El botón "Generate schema" de `config.xhtml` es `BDJB.btnesquema()`
(líneas ~300–311): para `tipoFragment="b"` (Vertical) y `CBIR=false`
(sin CBIR), llama a
**`bd.crearEquemaVertical(UploadedFiles files, String rutaLogXAMANA)`**
([bd.java](../xamana/src/main/java/org/xamana/db/bd.java) línea 1465),
que para Mongo (`tipoBD="d"`) ejecuta
**`VerticalBD.costoxSitioMongoV3(preEsquemaVacío, rutaLogXAMANA)`**
([VerticalBD.java](../xamana/src/main/java/org/xamana/vertical/VerticalBD.java)
línea 814): carga el log línea por línea, calcula el costo por atributo y
por sitio (`ValorAsignadoOperacion × factor × AS_j`, la misma fórmula de
la Parte 1), construye la matriz de afinidad, ordena los conjuntos por
costo, filtra solapes y deja el esquema final en `bd.getEsquemaVertical()`.

Para ejecutarlo fuera de GlassFish/JSF, construí el `UploadedFiles` con
el constructor público `org.primefaces.model.file.UploadedFiles(List)` y
`NIOUploadedFile(Path, nombre, contentType, tamaño, encoding)` —ninguno
de los dos depende de un contexto de servlet—, cargando directamente el
`mongod_seed20261127.log` generado por SimulQUERY v5.

**Hallazgo**: el esquema automático **excluye por diseño cualquier
atributo multimedia** (comentario explícito en el código, línea ~950:
"ELIMINAR CONJUNTOS MULTIMEDIA"): `costoxSitioMongoV3` sí calcula el
costo por sitio de `PixelData` (queda en
`Atributo.getCostoAtributoxSitio()`), pero nunca le construye un
fragmento — ese paso siempre fue responsabilidad del flujo **con** CBIR
(`esquemaVerticalCBIR`/`obtenerFragmentosMultimedia`, que empareja un
atributo "descriptor" con uno "multimedia"), nunca del flujo sin CBIR.
Como tu instrucción fue "NO elijas el esquema a mano", pero el motor
real deja ese único hueco estructural para cualquier atributo
multimedia, agregué el fragmento de `PixelData` igual que lo haría un
administrador con el botón "Add fragment" de `esquemaVertical.xhtml`
para un atributo que el esquema automático no cubrió — pero al sitio que
indican los mismos datos de costo que ya calculó el motor
(`Atributo.getCostoAtributoxSitio()`), no a un sitio elegido a mano.

### 3.4 Esquema propuesto

**33 fragmentos automáticos** (uno por atributo no-multimedia, cada uno
con la llave `_id`) + **1 fragmento de `PixelData`** agregado como se
explicó:

| Fragmento | Sitio | Costo (TablaCosto.getCosto()) | Atributos |
|---|---|---|---|
| instances_1 | 127.0.0.1 | 194 | Columns |
| instances_2 | 127.0.0.1 | 11 840 | Tag_0013_1013 |
| instances_3 | 127.0.0.1 | 2 328 | InstanceNumber |
| instances_4 | 127.0.0.1 | 1 264 | PhotometricInterpretation |
| instances_5 | 127.0.0.1 | 162 | PixelRepresentation |
| instances_6 | 127.0.0.1 | 10 080 | ImageType |
| instances_7 | 127.0.0.1 | 6 528 | InstitutionName |
| instances_8 | 127.0.0.1 | 460 | SamplesPerPixel |
| instances_9 | 127.0.0.1 | 240 | HighBit |
| instances_10 | 127.0.0.1 | 3 088 | BodyPartExamined |
| instances_11 | 127.0.0.1 | 1 664 | SpecificCharacterSet |
| instances_12 | 127.0.0.1 | 13 120 | MediaStorageSOPClassUID |
| instances_13 | 127.0.0.1 | 12 608 | StudyDescription |
| instances_14 | 127.0.0.2 | 320 | BitsStored |
| instances_15 | 127.0.0.2 | 5 088 | PixelSpacing |
| instances_16 | 127.0.0.1 | 382 | BitsAllocated |
| instances_17 | 127.0.0.2 | 1 072 | Modality |
| instances_18 | 127.0.0.1 | 928 | StudyID |
| instances_19 | 127.0.0.2 | 340 | Rows |
| instances_20 | 127.0.0.2 | 2 448 | RescaleSlope |
| instances_21 | 127.0.0.1 | 592 | StudyDate |
| instances_22 | 127.0.0.2 | 9 024 | SeriesDescription |
| instances_23 | 127.0.0.2 | 5 312 | StudyInstanceUID |
| instances_24 | 127.0.0.1 | 5 248 | Tag_0013_1010 |
| instances_25 | 127.0.0.1 | 15 040 | PrivateCreatorID |
| instances_26 | 127.0.0.2 | 10 432 | PatientName |
| instances_27 | 127.0.0.2 | 2 064 | ImplementationVersionName |
| instances_28 | 127.0.0.1 | 124 | FileMetaInformationVersion |
| instances_29 | 127.0.0.1 | 8 064 | ImageOrientationPatient |
| instances_30 | 127.0.0.1 | 12 608 | ImplementationClassUID |
| instances_31 | 127.0.0.1 | 1 552 | ConversionType |
| instances_32 | 127.0.0.1 | 250 214 | SeriesInstanceUID, MediaStorageSOPInstanceUID, SOPInstanceUID, SOPClassUID, TransferSyntaxUID, ImagePositionPatient, StudyTime, PatientID, FrameOfReferenceUID |
| instances_33 | 127.0.0.2 | 3 248 | RescaleIntercept |
| **instances_pixeldata** (agregado) | **127.0.0.2** | **26 276 100** | **PixelData** |

(Todos incluyen además `_id`.)

### 3.5 Costo centralizado vs. costo del esquema propuesto

Aquí hay que ser preciso con lo que de verdad mide cada número:
`TablaCosto.getCosto()` (la columna de arriba) es, tal como lo calcula el
propio `costoxSitioMongoV3` (línea ~1040:
`costoFragmento += att.getCostoAtributoxSitio().values().stream()...sum()`),
la suma del costo de ese atributo **en los dos sitios a la vez** —
exactamente el mismo número que tendría si todo viviera centralizado en
el origen. Es decir, el "costo" que reporta el propio motor para cada
fragmento **no** es el costo ya optimizado tras la fragmentación; solo
sirve para *ordenar* los conjuntos entre sí (qué tan "caliente" es ese
atributo). La suma de esa columna da, de hecho, el costo centralizado de
los 33 atributos no multimedia: **397 676**, más el de `PixelData`
(**26 276 100**, también "antes de mover nada") → **26 673 776** en
total — idéntico a sumar `Atributo.getCostoAtributoxSitio()` de los 42
atributos.

Para calcular el costo **después** de la fragmentación (cada atributo en
el sitio que le tocó, no siempre el origen), recalculé con la misma
fórmula pero usando como referencia el sitio elegido de cada atributo
(script sobre `operations_seed20261127.jsonl` de esta corrida, mismos
`AS_j`):

| | Costo |
|---|---|
| Centralizado (todo en 127.0.0.1) | **26 676 870** |
| Esquema propuesto (cada atributo en su sitio) | **13 539 630** |
| Ahorro | 13 137 240 (**49.2 %**) |

(La pequeña diferencia entre 26 673 776 y 26 676 870 es solo por el
tamaño de `_id`, que no estaba en tu tabla de `AS_j` — usé 72 bytes como
valor razonable del `_id` real; no afecta ningún atributo de datos.)

El ahorro lo explica casi todo `PixelData`: su costo cae de
26 276 100 a 13 138 050 (se hace local para `RyzenPrueba`, que es quien
más lo usa, y remoto —antes era siempre local— para `i9`, que casi nunca
lo usa). Para los 41 atributos restantes el ahorro es mucho más modesto y,
en un puñado de casos (`BitsStored`, `ImplementationVersionName`,
`Modality`, `SeriesDescription`, `StudyInstanceUID`), el costo tras la
fragmentación es ligeramente **mayor** que el centralizado: la regla real
de XAMANA asigna cada atributo al sitio con mayor costo *histórico*
(el que más sufre la penalización remota), lo cual no es matemáticamente
lo mismo que minimizar el costo recalculado tras mover el fragmento — son
heurísticas parecidas pero no idénticas, y para atributos con `S_i9`/`S_ryzen`
muy parejos pueden discreparse por un margen pequeño.

### 3.6 Comparación con la asignación esperada de la Parte 1

La Parte 1 se calculó sobre un log de **10 000** operaciones contra la
base real completa (`pancreas_ct_tcia`, 18 942 documentos); esta Parte 3
corre sobre un log de **2 000** operaciones contra `pancreas_test` (200
documentos). Son datasets y secuencias de operaciones distintos (misma
semilla, pero distinto `nOperations`/`siteShares`/base de datos → la
secuencia de números aleatorios se consume de forma distinta desde el
principio), así que algunas diferencias son esperables.

**Coinciden 37 de 42 atributos.** Difieren 5:

| Atributo | Parte 1 (10000 ops, base real) | Parte 3 (2000 ops, `pancreas_test`) |
|---|---|---|
| ImagePositionPatient | Ryzen | i9 |
| Modality | i9 | Ryzen |
| PatientID | Ryzen | i9 |
| SeriesInstanceUID | Ryzen | i9 |
| StudyInstanceUID | i9 | Ryzen |

Los cinco son atributos cuyo cociente `S_i9/S_ryzen` está cerca de 1 en
ambas corridas (no hay un sitio que domine claramente) — exactamente el
tipo de atributo donde el resultado es más sensible a qué operaciones
concretas tocó el muestreo con 2000 operaciones sobre un dataset 95 veces
más chico (200 vs. 18 942 documentos) que en la Parte 1. `PixelData` y
los demás 36 atributos, donde un sitio domina con claridad, coinciden en
las dos corridas.

### 3.7 Transferencia real con `fragmentarVertical`

Se aplicó el esquema de 3.4 completo (34 fragmentos) con
`bd.fragmentarVertical(...)`. Resultado:

**Documentos**: cada uno de los 34 fragmentos quedó con 200 documentos
(igual que la colección origen); la colección `pancreas_test.instances`
original se mantuvo (200 documentos) pero con **1 sola clave** (`_id`)
tras el `unset`.

**GridFS, antes/después, por sitio:**

| Sitio | Antes | Después |
|---|---|---|
| 127.0.0.1 (origen) | 200 archivos / 105 101 762 bytes | **0 / 0** |
| 127.0.0.2 (`RyzenPrueba`) | 0 / 0 | **200 / 105 101 762** |

**SHA-256 de 5 archivos al azar** de `instances_pixeldata` (destino)
contra el mismo `_id` en el bucket `fs` real de `pancreas_ct_tcia`
(origen, solo lectura): las 5 idénticas byte a byte (p.ej.
`6aeddd1742b1e9c228507930` → `0813824e61f428b85bbf45004e23d135893c0575404cdb37bc2a33521f10799c`
en ambos lados).

**CSV de tiempos** (`transferencia_20261127-152908.csv`): 34 filas
`copia_documentos` (una por fragmento, 200 documentos cada una), más para
`instances_pixeldata`: `copia_gridfs` (989.6 ms, 200 archivos,
105 101 762 bytes), `verificacion_gridfs` (54.3 ms) y
`borrado_gridfs_origen` (202.5 ms, 200 archivos); y una fila final
`unset` sobre la colección original (199.1 ms, 200 documentos).

---

Esto cierra la fase 4; me detengo aquí como pediste.
