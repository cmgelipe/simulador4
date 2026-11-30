# Informe FASE 3 — SimulQUERY v5 / XAMANA

Seguí en las ramas de las fases anteriores, sin push:

- `simulador_v4` → rama `v5` (sin commits nuevos: la Parte 1 es una corrida de la
  misma CLI de la fase 2, solo con `siteShares` fijo).
- `xamana` → rama `experimento-pancreas`, commit nuevo `4192f30` (Parte 2).

Todas las pruebas de XAMANA de la Parte 3 corrieron sobre una base de prueba
(`pancreas_test`) creada para la ocasión; en ningún momento se escribió sobre
`pancreas_ct_tcia` (solo se leyó de ella, de solo lectura, para construirla).

---

## PARTE 1 — SimulQUERY v5 con `siteShares` fijo (6000/4000)

Configuración: igual a la de la fase 2 (semilla `20261127`, sitios
`i9`/`Ryzen`, `pinned={"Ryzen":["PixelData"]}`, etc.) agregando
`"siteShares": [6000, 4000]`.

### Pruebas (repetidas igual que en la fase 2)

- **Determinismo (SHA-256)**: dos corridas con la misma configuración dieron
  los mismos tres hashes y `diff` sin diferencias:
  - `mongod_seed20261127.log` → `19042a005e6b577c483d8937e719c13e70519aa0b7c347e49285061e0d61046e`
  - `operations_seed20261127.jsonl` → `7863f11610ccc9a0ea149a83f94206292b75a7456c50c26e6b02f00e0d0dc481`
  - `run_seed20261127.json` → `adc884d32a2ffc685cca53f058ef5b68f64c1b570af6c12757dfd1f2b2947238`
- **Reparto exacto**: `operationsPerSite` dio **i9=6000** y **Ryzen=4000** (suma
  10000), tal cual se fijó en `siteShares`.
- **`PixelData` solo en Ryzen**: `attributeFrequencyPerSite.i9.PixelData = 0`,
  `attributeFrequencyPerSite.Ryzen.PixelData = 245`; sin traslape entre los
  `preferredSets` de los dos sitios.
- **Updates sin `PixelData` ni `predicateAttributes`**: de 2529 `update` en
  `operations_seed20261127.jsonl`, **0** tocan alguno de esos cuatro atributos.
- **Filtros con exactamente 1 documento**: de las 7488 operaciones con
  `filter` (find+update+delete), `countDocuments(filtro)` dio 1 en las 7488
  (0 incorrectas), verificado contra `pancreas_ct_tcia.instances` real (solo
  lectura).

### Operaciones por sitio y por tipo

| Sitio | find | update | delete | insert | Total |
|---|---|---|---|---|---|
| i9 | 1517 | 1513 | 1484 | 1486 | **6000** |
| Ryzen | 977 | 1016 | 981 | 1026 | **4000** |

### Accesos por atributo y por sitio (`attributeFrequencyPerSite`)

| Atributo | i9 | Ryzen | Atributo | i9 | Ryzen |
|---|---|---|---|---|---|
| BitsAllocated | 445 | 81 | MediaStorageSOPInstanceUID | 1622 | 1208 |
| BitsStored | 145 | 314 | Modality | 122 | 77 |
| BodyPartExamined | 465 | 89 | PatientID | 143 | 302 |
| Columns | 126 | 85 | PatientName | 125 | 312 |
| ConversionType | 140 | 89 | PhotometricInterpretation | 138 | 80 |
| FileMetaInformationVersion | 116 | 77 | **PixelData** | **0** | **245** |
| FrameOfReferenceUID | 451 | 85 | PixelRepresentation | 116 | 104 |
| HighBit | 138 | 76 | PixelSpacing | 123 | 299 |
| ImageOrientationPatient | 131 | 69 | PrivateCreatorID | 509 | 68 |
| ImagePositionPatient | 117 | 315 | RescaleIntercept | 129 | 299 |
| ImageType | 464 | 73 | RescaleSlope | 124 | 317 |
| ImplementationClassUID | 456 | 73 | Rows | 116 | 305 |
| ImplementationVersionName | 124 | 319 | SOPClassUID | 470 | 96 |
| InstanceNumber | 500 | 68 | SOPInstanceUID | 1553 | 1265 |
| InstitutionName | 146 | 89 | SamplesPerPixel | 455 | 78 |
| | | | SeriesDescription | 142 | 310 |
| | | | SeriesInstanceUID | 119 | 320 |
| | | | SpecificCharacterSet | 152 | 76 |
| | | | StudyDate | 123 | 75 |
| | | | StudyDescription | 481 | 78 |
| | | | StudyID | 116 | 109 |
| | | | StudyInstanceUID | 121 | 72 |
| | | | StudyTime | 1896 | 1079 |
| | | | Tag_0013_1010 | 128 | 87 |
| | | | Tag_0013_1013 | 446 | 87 |
| | | | TransferSyntaxUID | 466 | 82 |

---

## PARTE 2 — Transferencia de atributos multimedia con GridFS

Rama `experimento-pancreas`, commit `4192f30`. Resumen de lo implementado
(detalle completo en el mensaje del commit):

1. **`Atributo.gridfsBucket`** (getter/setter) +
   [migracion_gridfs_bucket.sql](../xamana/migracion_gridfs_bucket.sql)
   (`ALTER TABLE atributo ADD COLUMN IF NOT EXISTS gridfsBucket ...`, aditiva)
   y la misma columna agregada al `CREATE TABLE atributo` de
   [xamana.sql](../xamana/xamana.sql).
2. **UI mínima en `esquemaVertical.xhtml`** (fragmentación vertical **sin**
   CBIR): un campo de texto para el bucket (por defecto `"fs"`) y, por cada
   atributo de la tabla, un botón "Marcar multimedia" que llama a
   `BDJB.marcarMultimedia(att)` → `bd.validarYMarcarMultimedia(atributo, bucket)`.
3. **Validación GridFS**: si el atributo es `objectId`, comprueba que exista
   `"<bucket>.files"` y que una muestra de sus valores exista como `_id` ahí
   (`TransferenciaGridFS.referenciaGridFS`); si se cumple, asigna
   `gridfsBucket`; si no, lo deja `null` y la interfaz avisa.
4. **`bd.crearTablaVerticalMongo(TablaCosto, RegistroTiempos)`** ahora
   devuelve `boolean`: copia los documentos del fragmento (verificando que
   su número coincida con el de la colección origen) y, si el fragmento
   tiene un atributo multimedia con `gridfsBucket` y su sitio destino es
   distinto del origen, además copia con `GridFSBuckets` los archivos de ese
   atributo (mismo `_id`/`filename`/`metadata`/`chunkSize`) y verifica que
   el número de archivos y la suma de bytes coincidan entre origen y
   destino.
5. **`bd.fragmentarVertical`**: solo si **todos** los fragmentos quedaron
   verificados se borran del bucket origen los archivos ya copiados y se
   ejecuta el `unset` de la colección original; si alguno falla, no se borra
   nada, no se hace el `unset`, y el error queda en
   `bd.getMensajeErrorTransferencia()`. Si el sitio destino es el mismo que
   el origen, no se copian ni se borran archivos GridFS.
6. **`RegistroTiempos`**: CSV (`transferencia_<fecha-hora>.csv`, en la ruta
   configurable `bd.rutaRegistroTiempos`, por defecto el temporal del
   sistema) con una fila por etapa y fragmento (`copia_documentos`,
   `copia_gridfs`, `verificacion_gridfs`, `borrado_gridfs_origen`, `unset`),
   con nanosegundos/milisegundos, documentos, archivos y bytes.

Compiló limpio (`mvn -o compile` → BUILD SUCCESS) antes de este commit.

### Nota: "Ryzen de prueba" en el modelo de datos de XAMANA

Como ya se reportó en la fase 2b, XAMANA no tiene ningún campo de "nombre"
para un sitio: `sitio`/`sitio_conexion` identifican un sitio únicamente por
su dirección IP. "Ryzen de prueba" es, por lo tanto, solo la etiqueta que
usamos en este informe (y en la configuración de `sitio_conexion`) para
`127.0.0.2:27018`; no hay dónde guardar ese nombre dentro de XAMANA.

---

## PARTE 3 — Prueba de extremo a extremo (sobre `pancreas_test`, no sobre la base real)

### 3.1 Infraestructura levantada

- **Segundo `mongod` local**: `C:\Program Files\MongoDB\Server\8.0\bin\mongod.exe
  --bind_ip 127.0.0.2 --port 27018 --dbpath <temporal>` — levantó sin problema
  (MongoDB 8.0.4, el mismo binario que ya usa el servidor de
  `pancreas_ct_tcia` en 127.0.0.1:27017). PID y dbpath quedaron en el
  directorio de trabajo de esta sesión; **sigue corriendo** al cierre de este
  informe (ver "Estado final" más abajo para cómo detenerlo).
- **Registro del sitio en XAMANA**: la propia base MySQL/MariaDB `xamana`
  (root/`1122`, `localhost:3306`, ya existente en este equipo vía XAMPP) ya
  tenía tablas con datos reales; solo se **agregaron filas nuevas** a
  `sitio_conexion` (aditivo, sin tocar filas existentes):
  ```sql
  INSERT INTO sitio_conexion (direccion, puerto, basedatos, gestor, usuario, password) VALUES
  ('127.0.0.1', '27017', 'pancreas_test', 'd', '', ''),
  ('127.0.0.2', '27018', 'pancreas_test', 'd', '', '');
  ```
  y se aplicó `migracion_gridfs_bucket.sql` sobre esa misma base.
- **`pancreas_test`**: creada en el mismo `mongod` de siempre
  (127.0.0.1:27017), con los 200 primeros documentos de
  `pancreas_ct_tcia.instances` ordenados por `_id` y sus 200 archivos de
  `fs.files` (600 `fs.chunks`, 105 101 762 bytes en total) — copiados leyendo
  de `pancreas_ct_tcia` (sin modificarla) e insertando en `pancreas_test`.

### 3.2 Bugs preexistentes encontrados al intentar correr `fragmentarVertical` (no introducidos en esta fase)

Al ejecutar por primera vez `bd.fragmentarVertical()` para Mongo contra una
base XAMANA real, aparecieron **cuatro problemas previos**, ninguno
relacionado con GridFS ni con el código de esta fase, que ya bloqueaban
*cualquier* fragmentación vertical de Mongo (con o sin multimedia) desde
antes de la fase 2:

1. `tabla.umbral_op`/`umbral_des` son `NOT NULL` en el esquema pero nada en
   el flujo "sin CBIR" para Mongo los puebla (quedan `null`) → falla el
   primer `insert into Tabla` de `guardarDatos()`.
2. `fragmento.isCBIR`: el código de `crearTablaVerticalMongo`/
   `fragmentarVertical` siempre ha insertado esa columna, pero **no existe
   ni en la base real ni en el propio `CREATE TABLE fragmento` de
   `xamana.sql`** — es decir, este `INSERT` nunca pudo haber funcionado,
   en ninguna fase anterior.
3. `atributo.pk`: mismo caso (ya señalado como sospecha en la fase 2b,
   confirmado aquí en la práctica): el código inserta esa columna y no
   existe en `xamana.sql` ni en la base real.
4. `atributo.size` es `NOT NULL`, pero `bd.listaAtributosMongoDB()` nunca
   llama a `Atributo.setTamanio(...)` para Mongo (sí lo hace para
   PostgreSQL) — así que el `insert into Atributo` para cualquier atributo
   de Mongo fallaba por `size` nulo.
5. `tabla.ndesempenio`: el código hace `update Tabla set ndesempenio=...`
   pero esa columna **no existe ni en la base real ni en `xamana.sql`**.

Para poder ejecutar la prueba de punta a punta, **parché solo la base de
datos XAMANA de prueba** (agregar las columnas que faltan, nunca su
contenido ni filas existentes) y, en el programa de prueba (no en el código
de producción), fijé `umbral_op=0`, `umbral_des=0`, `tipo_frag="v"` y
`Atributo.setTamanio("0")` para los atributos de Mongo. **No toqué
`xamana.sql` ni ningún `.java` de producción para estos cinco puntos** — no
estaban en el alcance que pediste para esta fase, pero los reporto porque
sin parchearlos no es posible ejecutar `fragmentarVertical` para Mongo en
ninguna instalación real de XAMANA hoy, con o sin GridFS.

### 3.3 Esquema propuesto

Fragmentación vertical sin CBIR, construida a mano (como lo haría el
administrador en `esquemaVertical.xhtml`, el mismo método que usa la
interfaz: `bd.listaAtributosMongoDB()` + `bd.validarYMarcarMultimedia()` +
`bd.fragmentarVertical()`), con **PixelData marcado como multimedia**
(`bd.validarYMarcarMultimedia(pixelData, "fs")` → `reconocido=true`,
`gridfsBucket="fs"`):

| Fragmento | Sitio | Atributos |
|---|---|---|
| `instances_1` | `127.0.0.1` (mismo que el origen) | `_id` + los 41 atributos restantes (todos menos `PixelData`) |
| `instances_2` | `127.0.0.2` ("Ryzen de prueba") | `_id`, `PixelData` |

(El log de SimulQUERY v5 generado para `pancreas_test` —
`mongod_seed20261127.log`/`operations_seed20261127.jsonl`/`run_seed20261127.json`,
2000 operaciones, sitios `i9`=127.0.0.1:27017 y `RyzenPrueba`=127.0.0.2:27018,
`pinned={"RyzenPrueba":["PixelData"]}` — confirma que `PixelData` solo se
usa desde `RyzenPrueba` también en esta base de prueba, consistente con la
decisión de mandarlo a `127.0.0.2`. La fragmentación vertical **sin CBIR**
de XAMANA no tiene, hoy, ningún paso automático que lea ese log para decidir
el esquema — eso es lo que hacen otras pantallas con `costoxSitioMongoV2/V3`
— así que el esquema de arriba lo elegí yo, con el mismo criterio que vería
un administrador consultando ese log/reporte.)

### 3.4 Resultado de la corrida exitosa

**Documentos por fragmento y sitio** (antes/después, los dos iguales porque
la vertical no filtra filas):

| Fragmento | Sitio | Documentos |
|---|---|---|
| `instances_1` | 127.0.0.1 | 200 |
| `instances_2` | 127.0.0.2 | 200 |
| `instances` (original) | 127.0.0.1 | 200 (se mantiene; solo pierde todos los campos salvo `_id`) |

**GridFS, antes y después, por sitio:**

| Sitio | Antes (archivos / bytes) | Después (archivos / bytes) |
|---|---|---|
| 127.0.0.1 (origen) | 200 / 105 101 762 | **0 / 0** (borrados tras verificar) |
| 127.0.0.2 (destino) | 0 / 0 | **200 / 105 101 762** |

**Colección original (`pancreas_test.instances` en 127.0.0.1)**: antes, 200
documentos con 43 claves cada uno; después, 200 documentos con **1 clave**
(`_id`) — el `unset` corrió solo después de que ambos fragmentos verificaron
bien.

**Integridad de `PixelData` en el destino** (5 archivos al azar de
`instances_2`, descargados de `127.0.0.2:27018` y comparados por SHA-256
contra el mismo `_id` en el bucket `fs` real de `pancreas_ct_tcia`,
127.0.0.1:27017, de solo lectura):

| ObjectId | SHA-256 origen real | SHA-256 destino | Igual |
|---|---|---|---|
| 6aeddd5642b1e9c22850ee50 | ebfe5517a5108d... | ebfe5517a5108d... | ✔ |
| 6aeddd8742b1e9c2285141e4 | b7bdf6fd84a000... | b7bdf6fd84a000... | ✔ |
| 6aeddd4642b1e9c22850d28c | e33eab617f48ab... | e33eab617f48ab... | ✔ |
| 6aeddd5842b1e9c22850f270 | 1a441499b595fc... | 1a441499b595fc... | ✔ |
| 6aeddd6b42b1e9c22851127c | 363f21ed0edfca... | 363f21ed0edfca... | ✔ |

Las 5 son byte a byte idénticas.

**CSV de tiempos** de esta corrida
(`transferencia_20261127-145807.csv`, generado en la ruta configurada):

```
fragmento,etapa,nanos,milisegundos,documentos,archivos,bytes
instances_1,copia_documentos,125967000,125.967,200,0,0
instances_2,copia_documentos,58893400,58.8934,200,0,0
instances_2,copia_gridfs,1337773400,1337.7734,0,200,105101762
instances_2,verificacion_gridfs,78756800,78.7568,0,200,105101762
instances_2,borrado_gridfs_origen,301699100,301.6991,0,200,0
(coleccion original),unset,560144700,560.1447,200,0,0
```

(Las corridas anteriores de esta misma sesión que fallaron por los bugs de
la sección 3.2 generaron cada una su propio CSV parcial, sin las etapas de
GridFS/borrado/unset porque nunca llegaron ahí; quedan en el mismo
directorio como evidencia de esas fallas intermedias.)

### 3.5 Segunda prueba: fallo forzado

Antes de correr `fragmentarVertical`, y con `pancreas_test`/`fs` del
destino reiniciados a su estado limpio, se insertó deliberadamente en el
bucket `fs` del **destino** (127.0.0.2:27018) un archivo con el **mismo
`_id`** que uno de los `PixelData` reales (contenido distinto, basura) —
simulando una transferencia previa parcial/corrupta. Esto es un fallo real,
no simulado en el sentido de "if (forzarFallo)" dentro del código de
producción: la excepción la lanza el propio driver de MongoDB
(`E11000 duplicate key error ... fs.chunks index: files_id_1_n_1`) al
intentar `GridFSBucket.uploadFromStream` con un `_id` que ya existe, dentro
del método real `TransferenciaGridFS.copiarArchivos` llamado desde
`bd.crearTablaVerticalMongo`.

Resultado:

- `crearTablaVerticalMongo` capturó la excepción, devolvió `false`, y dejó
  el detalle en `bd.getMensajeErrorTransferencia()`:
  > `Fragmento instances_2: excepción E11000 duplicate key error collection: pancreas_test.fs.chunks index: files_id_1_n_1 dup key: { files_id: ObjectId('6aeddcf942b1e9c2285029c4'), n: 0 }`
- `fragmentarVertical` vio `todoVerificado=false` y **no** ejecutó el borrado
  de GridFS en el origen ni el `unset`.
- Verificado después de la corrida:
  - **Origen** (`127.0.0.1:27017`, `pancreas_test.instances`): sigue con
    **200 documentos de 43 claves cada uno** (sin `unset`).
  - **Origen GridFS**: sigue con **200 archivos / 600 chunks** (nada se
    borró).
  - **Destino**: `instances_2` quedó con 200 documentos (la copia de
    documentos, que es un paso previo e independiente, sí había
    terminado) pero su `fs.files` quedó en **189** archivos — la copia de
    GridFS se interrumpió a medio camino, exactamente donde se esperaba.

Esto confirma, con un fallo real (no artificial) a través del código de
producción, que "si alguna falla, no se borra nada y no se hace el unset".

### 3.6 Estado final del entorno de prueba

- `pancreas_test` quedó en el estado final de la corrida del fallo forzado
  (documentada arriba); no es necesario restaurarla (no es la base real).
- El segundo `mongod` (127.0.0.2:27018) **sigue corriendo** en el PID de
  esta sesión. Para detenerlo:
  ```powershell
  Get-Process -Id 29988 | Stop-Process
  ```
  (o cerrar la sesión de PowerShell/terminal donde quedó lanzado).
- El servidor MariaDB de XAMPP (`localhost:3306`) también quedó corriendo
  (ya existía como servicio de este equipo antes de esta sesión; solo se le
  agregaron las dos filas de `sitio_conexion` y las columnas aditivas
  mencionadas en 3.2, nunca se tocaron sus datos existentes).
- `pancreas_ct_tcia` (la base real) no se modificó en ningún momento;
  solo se leyó de ella para construir `pancreas_test`.
