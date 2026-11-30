# Informe FASE 10b — Corrección del desborde, limpieza y reintento de la migración real

Seguí en las ramas de las fases anteriores, sin push:

- `simulador_v4` → rama `v5`.
- `xamana` → rama `experimento-pancreas`, un commit nuevo: `852680f`.
- `MedidorTiempos` → rama `fragmentado` (sin commits nuevos en esta fase).

Nada se ejecutó en la máquina Ryzen; todo acceso a ella fue por conexión de
red remota desde la i9 (`mongosh "mongodb://192.168.100.10:27017/..."`).

---

## PARTE 1 — Corregir el desborde de `ndesempenio`

### 1.1 Columnas que guardan costos en MySQL

Búsqueda completa de `INSERT`/`UPDATE` que escriben costos de fragmentación
en `xamana`:

| Columna | Tipo antes | Dónde se escribe (archivo:línea) |
|---|---|---|
| `fragmento.ndesempenio` | `decimal(10,2)` | [xamana.sql:127](../xamana/xamana.sql); escrita desde `bd.java` líneas 502, 612, 684, 1781, 1786, 1899, 1904, **2109, 2114** (la que falló), `HMongo.java:576`, `HybridDesign.java:1139,1144,1351,1356,1445`, `AccessDataXamana.java:85` |
| `tabla.ndesempenio` | `decimal(10,2)` | [xamana.sql:302](../xamana/xamana.sql); escrita desde `bd.java` líneas 1538, 1575, 1640, `HybridDesign.java:1164,1383,1473` |
| `fragmento.noperaciones` | `decimal(10,2)` | [xamana.sql:126](../xamana/xamana.sql); son conteos de operaciones (`getNOperacionesAprox`), no costos — nunca pasan de unos pocos miles en esta corrida, no se tocó. |
| `crud.costo_operacion` | `smallint(2)` | [xamana.sql:109](../xamana/xamana.sql); es el peso TV por tipo de operación (find=1, delete=2, etc.), no un costo de fragmento — no se tocó. |

Solo `fragmento.ndesempenio` y `tabla.ndesempenio` guardan el costo real de
un fragmento/tabla completos y podían desbordar `decimal(10,2)` (máximo
99 999 999.99) — exactamente lo que pasó con `PixelData`
(249 097 428.00) en la fase 10.

### 1.2 Respaldo y migración

Respaldo antes de tocar la base: `xamana/backups/xamana_backup_20261129-013639.sql`
(79 025 bytes).

Migración nueva [migracion_fase10_costos.sql](../xamana/migracion_fase10_costos.sql):

```sql
ALTER TABLE `fragmento` MODIFY COLUMN `ndesempenio` DECIMAL(20,2) DEFAULT NULL;
ALTER TABLE `tabla` MODIFY COLUMN `ndesempenio` DECIMAL(20,2) DEFAULT NULL;
```

Aplicada sobre la base real de `xamana`; verificado con `SHOW COLUMNS`:
ambas columnas quedaron en `decimal(20,2)`. También actualizado
[xamana.sql](../xamana/xamana.sql) (líneas 127 y 302, aditivo/documental).

`mvn -o compile` → BUILD SUCCESS. Commit `852680f` (sin push).

---

## PARTE 2 — Limpiar el estado intermedio

Respaldo adicional justo antes de los `DELETE`:
`xamana/backups/xamana_backup_20261129-013930.sql` (79 025 bytes).

### 2.1 Ryzen

`db.getCollectionNames()` en `192.168.100.10:27017/pancreas_ct_tcia` (conexión
remota desde la i9) devolvió exactamente:
`fs.chunks, fs.files, instances_1, instances_4, instances_6, instances_7,
instances_9` — 7 colecciones, ni una de más ni de menos, cada una con
18 942 documentos/archivos y `fs.chunks` con 56 826. Coincide con lo
esperado → se ejecutó `db.dropDatabase()` (remoto). Verificación posterior:
`pancreas_ct_tcia` ya no aparece en `getMongo().getDBNames()` de la Ryzen.

### 2.2 i9

Antes de borrar: `pancreas_ct_tcia` tenía `fs.chunks, fs.files, instances,
instances_2, instances_3, instances_5, instances_8`, las cinco colecciones
de datos con 18 942 documentos cada una. Se borraron (`.drop()`) **solo**
`instances_2`, `instances_3`, `instances_5`, `instances_8`; no se tocó
`instances` ni `fs.*`.

Verificación posterior:

| Verificación | Resultado |
|---|---|
| `instances` documentos | 18 942 |
| `instances` claves por documento | 43 (`_id` + los 42 atributos originales) |
| `fs.files` | 18 942 |
| `fs.chunks` | 56 826 |
| Suma de `length` en `fs.files` | 2×2³²+1 364 257 426 = **9 954 192 018** |

Todo exacto.

### 2.3 MySQL

Localicé (sin asumir ciegamente los IDs del usuario) la fila huérfana real:

```sql
SELECT id_BD, nombre FROM bd;          -- id_BD=48, nombre='pancreas_ct_tcia'
SELECT * FROM tabla WHERE id_BD=48;    -- id_tabla=44, nombre='instances'
```

Coincidió exactamente con lo que supuso el usuario: **`id_tabla=44`**,
**`id_BD=48`**. `id_tabla=44` tenía 8 filas en `fragmento` (faltaba la de
`PixelData`, la que nunca llegó a insertarse por el error de la fase 10) y
49 filas en `atributo`. `id_BD=48` no tenía ninguna otra tabla asociada.

Se borró en orden de llaves foráneas:

```sql
DELETE FROM atributo   WHERE id_fragmento IN (SELECT id_fragmento FROM fragmento WHERE id_tabla=44);
DELETE FROM fragmento  WHERE id_tabla=44;
DELETE FROM tabla      WHERE id_tabla=44;
DELETE FROM bd         WHERE id_BD=48;
```

Verificación: 0 filas restantes en cada caso. `sitio_conexion` sin tocar (6
filas, igual que antes).

---

## PARTE 3 — Repetir los pasos 3b, 4 y 5

### 3.1 Esquema (antes de aplicar nada)

Corrí primero `EsquemaVerticalMongoCLI` con `aplicar=false`
(`02a_esquemaVerticalMongoCLI_aplicar_false.json`, sin tocar Mongo) para
confirmar que, con los datos ya restaurados en la i9 y la Ryzen limpia, el
esquema seguía siendo el mismo del informe 9/10 antes de arriesgar nada:
**9 fragmentos**, mismos 9 costos (64172, 171136, 223958, 282944, 379964,
444988, 478080, 548714, 249097428.0), costo centralizado 251 691 384.0,
costo propuesto 126 692 408.0, ahorro 49.7 % — idéntico. (El CLI no creó
ninguna fila nueva en `bd`/`tabla` con `aplicar=false`, verificado.)

Nota de infraestructura (sin relación con el resultado): `mvn -o
dependency:build-classpath` con la versión 3.7.0 fijada por defecto falló
en modo offline (dependencias de documentación de Maven no cacheadas); usé
`org.apache.maven.plugins:maven-dependency-plugin:2.6:build-classpath`, que
sí está completo en el repositorio local, para construir el *classpath* y
correr el CLI con `java -cp` directamente.

### 3.2 Correspondencia con los 8 patrones de `run_seed20261127.json`

| Fragmento (sitio) | Patrón de origen |
|---|---|
| instances_1 (i9, 379964.0) | i9 patrón #3: MediaStorageSOPClassUID, ConversionType, ImageType, Tag_0013_1013, FileMetaInformationVersion |
| instances_2 (Ryzen, 478080.0) | Ryzen patrón #2: SOPInstanceUID, ImageOrientationPatient, SeriesInstanceUID, PatientName, RescaleIntercept, PixelSpacing |
| instances_3 (i9, 444988.0) | i9 patrón #2: Columns, PhotometricInterpretation, Tag_0013_1010, TransferSyntaxUID, BitsAllocated, StudyDescription |
| instances_4 (Ryzen, 282944.0) | Ryzen patrón #3: HighBit, StudyDate, MediaStorageSOPInstanceUID, PatientID, SeriesDescription |
| instances_5 (i9, 223958.0) | i9 patrón #1: InstanceNumber, SamplesPerPixel, BodyPartExamined, FrameOfReferenceUID, Modality |
| instances_6 (Ryzen, 64172.0) | Ryzen patrón #1: RescaleSlope, Rows, StudyID, BitsStored, SpecificCharacterSet |
| instances_7 (i9, 548714.0) | i9 patrón #4: InstitutionName, ImplementationClassUID, StudyTime, SOPClassUID, PrivateCreatorID |
| instances_8 (Ryzen, 171136.0) | Ryzen patrón #4 **sin** PixelData: PixelRepresentation, ImplementationVersionName, ImagePositionPatient, StudyInstanceUID |
| instances_9 (Ryzen, 249097428.0) | El `PixelData` del patrón Ryzen #4, separado a su propio fragmento (el flujo sin CBIR nunca mete un atributo multimedia en un fragmento normal) |

Los 8 patrones cubren exactamente los 9 fragmentos (uno se partió en dos:
`instances_8` + `instances_9`), igual que en los informes 9 y 10.

### 3.3 `02b` — aplicar=true

Con el esquema confirmado idéntico, corrí `EsquemaVerticalMongoCLI` con
`02b_esquemaVerticalMongoCLI_aplicar_true_resuelto.json`. **El esquema que
propuso de nuevo, inmediatamente antes de llamar a `fragmentarVertical`,
fue exactamente el mismo de 3.1** (mismos 9 fragmentos/costos) — no hubo
necesidad de detenerse.

`fragmentarVertical` corrió **sin errores** esta vez (con el fix de la
Parte 1 ya aplicado): `insert into Fragmento(...)` para `instances_9`
(PixelData) ya no desbordó `ndesempenio`.

Duración total: **41 min 38 s** (01:44:13–02:25:51), de los cuales ~23 min
fueron la copia de GridFS por Wi-Fi (más lenta que en el intento de la fase
10, que tardó ~13.7 min para el mismo paso — variabilidad de la red Wi-Fi,
no un problema del código).

**CSV de tiempos completo**
(`corrida_real/salida/csv_esquema_aplicar_true.csv/transferencia_20261129-014421.csv`):

| Fragmento | Etapa | ms | documentos | archivos | bytes |
|---|---|---|---|---|---|
| instances_1 | copia_documentos | 3959.3 | 18942 | 0 | 0 |
| instances_2 | copia_documentos | 172029.9 | 18942 | 0 | 0 |
| instances_3 | copia_documentos | 3231.5 | 18942 | 0 | 0 |
| instances_4 | copia_documentos | 169306.2 | 18942 | 0 | 0 |
| instances_5 | copia_documentos | 3018.8 | 18942 | 0 | 0 |
| instances_6 | copia_documentos | 138403.8 | 18942 | 0 | 0 |
| instances_7 | copia_documentos | 3085.8 | 18942 | 0 | 0 |
| instances_8 | copia_documentos | 172766.9 | 18942 | 0 | 0 |
| instances_9 | copia_documentos | 163708.4 | 18942 | 0 | 0 |
| instances_9 | **copia_gridfs** | 1378709.1 | 0 | 18942 | 9954192018 |
| instances_9 | verificacion_gridfs | 157426.9 | 0 | 18942 | 9954192018 |
| instances_9 | **borrado_gridfs_origen** | 76001.2 | 0 | 18942 | 0 |
| (colección original) | **unset** | 46758.0 | 18942 | 0 | 0 |

(Los fragmentos destinados a la Ryzen —2,4,6,8,9— tardan ~140–170 s cada
uno en `copia_documentos` por la latencia de red; los destinados a la i9
—1,3,5,7— tardan ~3 s, igual que en los informes anteriores.)

### 3.4 Verificaciones obligatorias (todas pasaron)

**Fragmentos, por sitio** (18 942 documentos cada uno, exactamente sus
atributos + `_id`):

| Sitio | Fragmentos verificados |
|---|---|
| i9 (192.168.100.14) | instances_1, instances_3, instances_5, instances_7 |
| Ryzen (192.168.100.10) | instances_2, instances_4, instances_6, instances_8, instances_9 |

Las claves de cada fragmento coincidieron exactamente con la lista de
atributos del esquema (verificado con `findOne()` + `Object.keys()` en
cada uno, por conexión remota a la Ryzen).

**GridFS**:

| Sitio | Archivos | Chunks | Suma `length` |
|---|---|---|---|
| Ryzen | 18 942 | 56 826 | 9 954 192 018 |
| i9 | 0 | 0 | — |

**`instances` en la i9**: 18 942 documentos, con **solo** la clave `_id`.

**20 SHA-256 de `sha256_antes.json`**: recalculados contra `fs.chunks` de
la Ryzen (concatenando los chunks de cada `pixelDataObjectId`, ordenados
por `n`, con `crypto.createHash('sha256')` en `mongosh`, conectado
remotamente): **20/20 coinciden** exactamente con los hashes guardados
antes de aplicar.

### 3.5 Paso 4 — Exportar el esquema

El `id_tabla` real que generó esta corrida fue **45** (no 44: ese id se
borró en la Parte 2 y MySQL asignó uno nuevo al crear la fila de `tabla`
de nuevo; `id_BD=49` para `pancreas_ct_tcia`). Verificado en MySQL: 9 filas
en `fragmento` (`id_tabla=45`) y 51 en `atributo` (42 atributos de datos +
9 filas de `_id`, una por fragmento).

Corrí `ExportarEsquemaCLI` con `04_exportar_esquema_resuelto.json`
(`idTabla: 45`) → escribió
`corrida_real/salida/esquema_exportado.json` (42 atributos + `_id`, cada
uno con su fragmento y sitio; `PixelData` marcado `multimedia: true`,
`gridfsBucket: "fs"`, sitio `192.168.100.10`). Copiado a
`corrida_real/paquete_ryzen/esquema_exportado.json`.

### 3.6 Paso 5 — Medidor fragmentado en la i9

`05a_medidor_fragmentado_i9_resuelto.json`, leyendo `esquema_exportado.json`
(sin tocar el MySQL remoto): 1 calentamiento descartado + 30 repeticiones.

- **Operaciones medidas**: 3747 (igual que en el paso 1 de la fase 8/10).
- **Total por repetición**: media **990.67 ms**, desviación estándar
  **253.47 ms**, mínimo **659.38 ms**, máximo **1429.96 ms**.
- **Duración total** (suma de las 30 repeticiones medidas): **29.72 s**.
- **CSV**: `corrida_real/salida/fragmentado_i9.csv` (112 441 líneas:
  cabecera + 30×(3747 operaciones + 1 fila `total`)).

El tiempo por repetición en modo fragmentado (~991 ms) es mayor que el
medido en modo centralizado en la fase 8/10 (~730 ms): cada operación
fragmentada puede implicar varias idas y vueltas a Mongo (una por
fragmento involucrado) en vez de una sola, y las operaciones sobre
fragmentos de la Ryzen pagan además la latencia de red — esperable antes
de medir el lado de la Ryzen (pendiente, fuera del alcance de esta fase,
que pidió solo la i9).

---

Esto cierra la fase 10b; me detengo aquí como pediste.
