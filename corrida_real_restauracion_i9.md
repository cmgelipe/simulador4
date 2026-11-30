# Restauración de `pancreas_ct_tcia` en la i9 desde el respaldo de la fase 8

Solicitado tras la fase 11a, para revertir en Mongo (solo en la i9) la
fragmentación vertical real aplicada en la fase 10b. No se tocó la Ryzen
(192.168.100.10) ni la base MySQL de XAMANA.

## 1. Respaldo usado

Ruta real (no está dentro de `simulador_v4/`, sino en
`NetBeansProjects/respaldos_fase8/`, un nivel arriba de lo que indicaba el
pedido):

`C:\Users\cmgel\Documents\NetBeansProjects\respaldos_fase8\20261128-233835\mongodump\pancreas_ct_tcia\`

**Tamaño total**: 9.4 GiB. Archivos y tamaños:

| Archivo | Bytes |
|---|---|
| `fs.chunks.bson` | 9 957 715 230 |
| `fs.files.bson` | 5 909 904 |
| `instances.bson` | 33 405 805 |
| `fs.chunks.metadata.json` | 300 |
| `fs.files.metadata.json` | 303 |
| `instances.metadata.json` | 176 |
| `prelude.json` | 50 |

## 2. Estado antes de borrar (verificado, no asumido)

`pancreas_ct_tcia` en la i9 tenía, al momento de esta tarea:

| Colección | Documentos |
|---|---|
| `instances` | 18 942 (solo con `_id`, confirmado con `Object.keys()`) |
| `instances_1` | 18 942 |
| `instances_3` | 18 942 |
| `instances_5` | 18 942 |
| `instances_7` | 18 942 |
| `fs.files` | 0 |
| `fs.chunks` | 0 |

Coincide exactamente con lo que suponía el usuario.

Se ejecutó `db.dropDatabase()` sobre `pancreas_ct_tcia` en la i9.

## 3. Restauración

`mongorestore.exe --host 192.168.100.14 --port 27017 --db pancreas_ct_tcia`
sobre el dump de arriba. Duración: 3m17s. Resultado reportado por la
herramienta: **94 710 documentos restaurados, 0 fallidos**
(18 942 `instances` + 18 942 `fs.files` + 56 826 `fs.chunks` = 94 710).
Índices de `fs.files` (`filename_1_uploadDate_1`) y `fs.chunks`
(`files_id_1_n_1`, único) restaurados correctamente.

## 4. Verificación posterior

| Verificación | Esperado | Obtenido | OK |
|---|---|---|---|
| `instances` documentos | 18 942 | 18 942 | ✅ |
| `instances` claves por documento | 43 (42 atributos + `_id`) | 43 | ✅ |
| `fs.files` archivos | 18 942 | 18 942 | ✅ |
| `fs.chunks` chunks | 56 826 | 56 826 | ✅ |
| Suma de `length` en `fs.files` | 9 954 192 018 | 9 954 192 018 | ✅ |
| 20 SHA-256 de `sha256_antes.json` | coinciden | **20/20 coinciden** | ✅ |

Los 20 hashes se verificaron reconstruyendo cada archivo de `PixelData`
concatenando sus `fs.chunks` (ordenados por `n`) por `ObjectId`, igual
metodología que registró `sha256_antes.json`, y comparando contra el
`sha256` guardado ahí para cada uno de los 20 `_id` de la muestra.

## 5. Qué no se tocó

- La Ryzen (192.168.100.10): ninguna conexión, lectura ni escritura.
- La base MySQL de XAMANA: sin cambios. La metadata de fragmentos/atributos
  de la corrida aplicada en la fase 10b sigue ahí (esta tarea solo revirtió
  los datos de Mongo en la i9, no la metadata de XAMANA ni el estado de la
  Ryzen).

`pancreas_ct_tcia` en la i9 quedó, en Mongo, igual que al cierre de la
fase 8 (antes de cualquier fragmentación).
