# Informe FASE 8 — Corrida real, PASOS 0 y 1 (reintento)

Sitios reales: i9 = `192.168.100.14:27017` (origen, esta máquina) y Ryzen =
`192.168.100.10:27017`. Sigo en las ramas de las fases anteriores sin
commits adicionales de código salvo el de la Parte 0.7 (ver abajo). Ningún
push en ningún repo. No se ejecutó esquema ni fragmentación.

Este informe **reemplaza por completo** al anterior (`corrida_real_informe_8.md`
original), que solo documentaba el fallo de conectividad del primer
intento. Ese fallo ya fue corregido por el usuario (`bindIp`/firewall en
las dos máquinas, y limpieza de `pancreas_ct_tcia` en la Ryzen) antes de
este reintento.

---

## PASO 0

### 0.1 Conectividad

```
mongosh "mongodb://192.168.100.14:27017" --eval "db.runCommand({ping:1})"  → { ok: 1 }
mongosh "mongodb://192.168.100.10:27017" --eval "db.runCommand({ping:1})"  → { ok: 1 }
```

**Ryzen sin `pancreas_ct_tcia`**: `listDatabases` contra `192.168.100.10`
devuelve `['HITO_simple', 'Hito', 'admin', 'config', 'local', 'prueba',
'testdb']` — `pancreas_ct_tcia` no existe. `db.getCollectionNames()` sobre
esa base (inexistente) también da `[]`. Verificación OK.

### 0.2 Estado inicial de `pancreas_ct_tcia` en la i9

| Métrica | Valor | Esperado |
|---|---|---|
| `instances.countDocuments()` | **18 942** | 18 942 ✓ |
| `fs.files.countDocuments()` | **18 942** | 18 942 ✓ |
| `fs.chunks.countDocuments()` | **56 826** | 56 826 ✓ |
| Suma de `length` de `fs.files` | **9 954 192 018 bytes** (~9.27 GiB) | (sin valor objetivo dado, solo reportar) |

Las tres cifras exigidas coinciden exactamente.

### 0.3 Respaldos y verificación por restauración

- **mongodump**: `respaldos_fase8/20261128-233835/mongodump/pancreas_ct_tcia/`
  — **9.4 GB**.
- **mysqldump**: `xamana/backups/xamana_backup_20261128-233835.sql` (copia
  también en `respaldos_fase8/20261128-233835/`) — **75 816 bytes**, sin
  errores.
- **Verificación**: `mongorestore --nsFrom "pancreas_ct_tcia.*" --nsTo
  "pancreas_restore_check.*"` sobre el dump completo, en el mismo `mongod`
  de la i9. Conteos tras restaurar: `instances=18942`, `fs.files=18942`,
  `fs.chunks=56826`, suma de `length` **idéntica bit a bit** a la del
  punto 0.2 (mismo valor Int64 `low=1364257426, high=2`). Base temporal
  borrada con `db.dropDatabase()` → `{ ok: 1, dropped: 'pancreas_restore_check' }`.

Ni el `mongodump` ni la restauración (en base separada) tocaron
`pancreas_ct_tcia`.

### 0.4 XAMANA — `sitio_conexion`

Respaldo hecho (ver 0.3) **antes** de este `INSERT` aditivo:

```sql
INSERT INTO sitio_conexion (direccion, puerto, basedatos, gestor, usuario, password) VALUES
('192.168.100.14', '27017', 'pancreas_ct_tcia', 'd', '', ''),
('192.168.100.10', '27017', 'pancreas_ct_tcia', 'd', '', '');
```

Filas previas (`pancreas_test`, `HITO`) intactas. Revisé todos los
archivos de `corrida_real/` buscando `127.0.0.1`/`dirbd` hardcodeado:
**ninguno tenía la dirección de origen fija** — todos usaban el marcador
`IP_I9` (sustituido en el punto 0.5), así que no hizo falta ningún cambio
adicional de "dirección de origen" más allá de esa sustitución.

### 0.5 Sustitución de marcadores

`sed -i 's/IP_I9/192.168.100.14/g; s/IP_RYZEN/192.168.100.10/g'` sobre
los 10 archivos de `corrida_real/` (`*.json`, `*.txt`, `README.md`).
Verificado: `grep -rl "IP_I9\|IP_RYZEN" corrida_real/` → sin resultados.

### 0.6 Generación del log (10 000 operaciones, semilla 20261127, 75/25)

Comando: `java -cp target/classes;<classpath> com.simulador.v5.SimulQueryV5
corrida_real/01_simulquery_v5_config.json corrida_real/salida`

**Determinismo (SHA-256)**: corrida repetida en `corrida_real/salida2`
(borrada después de comparar), mismos tres hashes en ambas corridas:

| Archivo | SHA-256 |
|---|---|
| `mongod_seed20261127.log` | `d90173bb44caca4b4a969cdfbf5aa4db4271a16dfc29f0c10460c8c212ad7654` |
| `operations_seed20261127.jsonl` | `b56519c8605e22fd5409ea20bd4052dc4a9c87f3e310bb86c97847fee63cf2c7` |
| `run_seed20261127.json` | `9887c4b3c99c33bffe2616f12df4c5d612b515ec8c67b1f2537201ec0f916f0c` |

**Reparto por sitio y tipo** (10 000 operaciones):

| Sitio | find | update | delete | insert | Total |
|---|---|---|---|---|---|
| i9 | 1918 | 1829 | 1863 | 1890 | **7500** |
| Ryzen | 608 | 605 | 640 | 647 | **2500** |

**PixelData solo en Ryzen**: 155 proyecciones con `PixelData` en Ryzen,
**0** en i9.

**Ningún `$set` prohibido**: 0 operaciones `update` con `PixelData` o
`_id` dentro de `$set` (sobre 2434 updates con `measure=true`).

**Filtros `{_id}` con exactamente 1 documento — TODOS, no muestra**:
7463 operaciones tienen filtro por `_id` (2526 find + 2434 update + 2503
delete), con **6170 valores de `_id` distintos**. Verificación vía
`db.instances.countDocuments({_id: {$in: ids}})` contra la colección real
(solo lectura): **6170 de 6170 coinciden** (como `_id` es la llave única
de Mongo, "coincide" aquí equivale a "existe en la colección": ninguno
quedó en 0 documentos).

**`measure=true` por sitio**: i9 = **3747**, Ryzen = **1213** (suma 4960 =
2526 find + 2434 update; `insert`/`delete` siguen con `measure=false`).

**Los 8 patrones** (`run.json` → `queryPatterns`):

| Sitio | # | Tamaño | Atributos |
|---|---|---|---|
| i9 | 0 | 5 | InstanceNumber, SamplesPerPixel, BodyPartExamined, FrameOfReferenceUID, Modality |
| i9 | 1 | 6 | Columns, PhotometricInterpretation, Tag_0013_1010, TransferSyntaxUID, BitsAllocated, StudyDescription |
| i9 | 2 | 5 | MediaStorageSOPClassUID, ConversionType, ImageType, Tag_0013_1013, FileMetaInformationVersion |
| i9 | 3 | 5 | InstitutionName, ImplementationClassUID, StudyTime, SOPClassUID, PrivateCreatorID |
| Ryzen | 0 | 5 | RescaleSlope, Rows, StudyID, BitsStored, SpecificCharacterSet |
| Ryzen | 1 | 6 | SOPInstanceUID, ImageOrientationPatient, SeriesInstanceUID, PatientName, RescaleIntercept, PixelSpacing |
| Ryzen | 2 | 5 | HighBit, StudyDate, MediaStorageSOPInstanceUID, PatientID, SeriesDescription |
| Ryzen | 3 | 5 | PixelRepresentation, **PixelData**, ImplementationVersionName, ImagePositionPatient, StudyInstanceUID |

`PixelData` (pinned a Ryzen) cae en el patrón 3 de Ryzen, como exige la
configuración.

### 0.7 `conexiones.json` sin MySQL remoto para el medidor centralizado

Cambio de código en `MedidorTiempos` (rama `fragmentado`), commit
**`563f7f7`** ("Exportar solo las conexiones de sitio_conexion a JSON
(sin fragmentos)"):

- `EsquemaMySQL.exportarConexiones(cfg, destino)`
  ([EsquemaMySQL.java](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EsquemaMySQL.java))
  reutiliza `cargarSitios(...)` (ya existente, fase 7) y escribe el mismo
  formato que `exportarJSON` pero con `"atributos": []`.
- Nueva clase `ExportarConexionesCLI` (análoga a `ExportarEsquemaCLI` de
  la fase 7).
- `cargarDesdeArchivo` relajado: antes exigía `porAtributo` no vacío
  (`"no tiene atributos"`); ahora solo exige que `"sitios"` no esté
  vacío, y tolera `atributos` ausente o `[]` — necesario porque un
  archivo de solo-conexiones nunca tiene fragmentos.

Ejecución real (en la i9, contra el MySQL local de XAMANA):

```
java -cp MedidorTiempos-shaded.jar medidortiempos.fragmentado.ExportarConexionesCLI corrida_real/03c_exportar_conexiones.json corrida_real/salida/conexiones.json
```

Resultado (`corrida_real/salida/conexiones.json`):

```json
{"idTabla": null, "atributoLlave": null, "atributos": [],
 "sitios": {
   "192.168.100.10": {"puerto": 27017, "basedatos": "pancreas_ct_tcia", "usuario": "", "password": ""},
   "192.168.100.14": {"puerto": 27017, "basedatos": "pancreas_ct_tcia", "usuario": "", "password": ""}
 }}
```

[`03b_medidor_centralizado_ryzen.json`](corrida_real/03b_medidor_centralizado_ryzen.json)
ajustado: el bloque `"mysql"` (que requería abrir el 3306 de la i9 desde
la Ryzen) se reemplazó por `"esquemaArchivo": "./conexiones.json"`. Probé
el flujo completo (exportar + `MedidorTiemposCLI` leyendo ese archivo) en
esta misma máquina antes de armar el paquete; funciona.

### 0.8 `corrida_real/paquete_ryzen/`

Contenido armado:

| Archivo | Origen |
|---|---|
| `MedidorTiempos-shaded.jar` | `mvn -o package` sobre `MedidorTiempos` (rama `fragmentado`), 6 558 866 bytes |
| `operations_seed20261127.jsonl` | copiado de `corrida_real/salida/` |
| `conexiones.json` | generado en 0.7 |
| `03b_medidor_centralizado_ryzen.json` | rutas reescritas a relativas (`./operations_seed20261127.jsonl`, `./conexiones.json`, `./centralizado_ryzen.csv`) |
| `05b_medidor_fragmentado_ryzen.json` | idem, `esquemaArchivo` apuntando a `./esquema_exportado.json` (todavía no existe — llega después, como indicó el usuario) |
| `COMANDOS_RYZEN.txt` | comandos exactos para Ubuntu (verificación de conectividad, `MedidorTiemposCLI` con 03b, y con 05b una vez copiado `esquema_exportado.json`) |

No se ejecutó nada de esto en la Ryzen real desde aquí (ese paquete está
pensado para copiarse y correr allá).

---

## PASO 1 — Medidor centralizado en la i9

### Qué hace exactamente el modo centralizado (verificado en el código)

[`EjecutorCentralizado.java`](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EjecutorCentralizado.java):
para `find`, lee con el filtro/proyección tal cual (y descarga GridFS si
la proyección incluye `PixelData`); **para `update`, ejecuta
`col.updateOne(op.filter, op.update)` real** sobre
`pancreas_ct_tcia.instances` — no es una simulación ni un *dry run*. Esto
significa que la corrida de abajo (1 calentamiento descartado + 30
repeticiones) aplicó **31 veces** cada uno de los 1829 `update`
medibles del sitio i9, escribiendo valores sintéticos (vía `$set`, nunca
sobre `_id` ni `PixelData`, como confirmó la Parte 0.6) sobre los
documentos reales de la base de producción. Esto estaba previsto: es la
razón por la que el PASO 0 exigió el respaldo y su verificación *antes*
de este paso. El respaldo de 0.3 permite revertir los valores de atributo
si se necesitara, aunque el número de documentos/archivos no cambió (ver
abajo).

### Ejecución

```
java -cp MedidorTiempos-shaded.jar medidortiempos.fragmentado.MedidorTiemposCLI corrida_real/03a_medidor_centralizado_i9.json
```

- **Operaciones medidas por repetición**: 3747 (`measure=true` del sitio
  i9; 1918 find + 1829 update).
- **Repeticiones**: 1 calentamiento (descartado, no entra al CSV) + 30
  medidas.
- **Duración total de la corrida** (JVM + calentamiento + 30 repeticiones,
  medida con `time`): **24.14 s**.
- **CSV**: [`corrida_real/salida/centralizado_i9.csv`](corrida_real/salida/centralizado_i9.csv)
  (112 441 líneas: cabecera + 30 × (3747 filas por operación + 1 fila
  `total`)).

**Total por repetición** (columna `tipo=total`, nanosegundos → ms, n=30):

| Estadístico | Valor |
|---|---|
| Media | 730.14 ms (730 137 016.7 ns) |
| Desviación estándar | 75.61 ms (75 612 042.7 ns) |
| Mínimo | 600.32 ms (600 316 700 ns) |
| Máximo | 953.11 ms (953 107 000 ns) |

### Verificación final

```
instances: 18942
fs.files:  18942
fs.chunks: 56826
```

Idéntico al estado inicial de la Parte 0.2 — el modo centralizado no
agregó ni borró documentos ni archivos (solo modificó, in-place, los
atributos de `$set` de los documentos que tocó `update`, como se explicó
arriba).

---

Me detengo aquí, como pediste. No se tocó el esquema ni se ejecutó
`fragmentarVertical` en ningún momento de esta fase.
