# Informe FASE 10 — Corrida real, Paso 3b (DETENIDO por fallo)

Rama vigente: `xamana` → `experimento-pancreas` (sin commits nuevos: no se
tocó código en esta fase, solo configuración de `corrida_real/`).
Ningún push en ningún repo. **No se ejecutó nada en la Ryzen**: todas las
verificaciones contra 192.168.100.10 se hicieron por conexión remota de
solo lectura desde la i9 (`mongosh`), nunca ejecutando un proceso en esa
máquina.

**Resumen**: el Paso 3b falló a mitad de camino. `fragmentarVertical`
alcanzó a copiar los datos de los 9 fragmentos (documentos + GridFS
completo de `PixelData`) a sus sitios correspondientes, pero se cayó en
el último paso de metadata de MySQL para el fragmento 9 (`PixelData`) por
un desborde de columna `decimal`. Como consecuencia, **el paso final de
limpieza del origen (unset + borrado de GridFS en la i9) nunca se
ejecutó**: la colección `instances` y el GridFS originales en la i9 están
intactos, pero además hay copias completas de todos los fragmentos ya
escritas (incluida una copia duplicada de los ~9.27 GiB de `PixelData` en
la Ryzen). No se perdió ningún dato, pero el sistema queda en un estado
intermedio que hay que resolver antes de continuar. **No se ejecutaron
los Pasos 4 y 5**, como exige el procedimiento.

---

## 1. Preparación (antes de aplicar)

### 1.1 Selección de 20 `_id` con la semilla 20261127

Metodología: se generaron 20 índices distintos en `[0, 18942)` con
`java.util.Random(20261127)`, consumiendo `nextInt(18942)` hasta reunir 20
valores únicos (mismo criterio "por índice, sin `$sample`, con el Random
de la semilla" que usa
[GeneradorV5.java:264](../simulador_v4/src/main/java/com/simulador/v5/GeneradorV5.java#L264)).
Los índices se aplicaron sobre `instances.find().sort({_id:1})` (orden
ascendente, igual que `idsReales` en `GeneradorV5`).

Índices generados (en el orden en que `Random` los produjo):
`18333, 7861, 14317, 14527, 16044, 11587, 5312, 10223, 9845, 6375, 5838,
4400, 8664, 10332, 8259, 320, 647, 5456, 1938, 14`.

Para cada uno de los 20 `_id` resultantes se guardó el `ObjectId` de
`PixelData` y el SHA-256 del archivo de GridFS correspondiente en la i9,
en
[corrida_real/salida/sha256_antes.json](corrida_real/salida/sha256_antes.json).
El SHA-256 se calculó concatenando los `fs.chunks` ordenados por `n`
(con `require('crypto')` dentro de `mongosh`; `GridFSBucket` no está
expuesto como global en ese shell, así que se leyó manualmente).

### 1.2 Verificación previa de `02b` contra el informe 9

Antes de aplicar nada, se corrió una vez más `EsquemaVerticalMongoCLI`
con `aplicar=false` (mismo log, mismos `AS_j`) para confirmar que el
esquema propuesto seguía siendo idéntico al del informe 9:

```
mvn -o org.codehaus.mojo:exec-maven-plugin:3.1.0:java -Dexec.classpathScope=compile \
  -Dexec.mainClass=org.xamana.cli.EsquemaVerticalMongoCLI \
  -Dexec.args="...02a_esquemaVerticalMongoCLI_aplicar_false.json"
```

**Coincide exactamente**: 9 fragmentos, mismos sitios, mismos atributos,
mismos costos (251 691 384 centralizado, 126 692 408 propuesto, 49.7% de
ahorro) — solo cambia el orden en que se listan (no es determinista de
una corrida a otra; ver la nota sobre `HashMap`/mapas sin orden fijo en
la Parte 1 de la fase 6, que sigue aplicando aquí a nivel de iteración,
aunque no afecta el contenido de cada fragmento). Con esto confirmado, se
procedió a `02b` (`aplicar=true`).

Nota técnica sobre cómo se ejecutó: el comando
`mvn -o org.codehaus.mojo:exec-maven-plugin:3.1.0:java` con sus
parámetros por defecto falló con
`NoClassDefFoundError: jakarta/faces/model/SelectItem` porque esa
dependencia está en `scope=provided`
([pom.xml:24](../xamana/pom.xml#L24)) y el plugin `exec:java` no incluye
ese scope por defecto. Se resolvió agregando
`-Dexec.classpathScope=compile` (no es un cambio de código, solo de cómo
se invoca Maven).

### 1.3 Respaldo de MySQL

`mysqldump -u root -p1122 xamana > backups/xamana_backup_20261129-003420.sql`
(75 928 bytes, sin errores), antes de aplicar nada.

---

## 2. Ejecución de `02b` (`aplicar=true`) y el fallo

Comando:

```
mvn -o org.codehaus.mojo:exec-maven-plugin:3.1.0:java -Dexec.classpathScope=compile \
  -Dexec.mainClass=org.xamana.cli.EsquemaVerticalMongoCLI \
  -Dexec.args="...02b_esquemaVerticalMongoCLI_aplicar_true_resuelto.json"
```

(`02b_esquemaVerticalMongoCLI_aplicar_true_resuelto.json` es una copia de
`02b_esquemaVerticalMongoCLI_aplicar_true.json` de la fase 7 con los
marcadores `RUTA_...` sustituidos por las rutas reales de
`corrida_real/salida/`; el archivo original de la fase 7 queda intacto en
el repo con sus marcadores.)

Duración hasta el fallo: **~28.7 minutos** (suma de las etapas del CSV,
sección 2.2).

### 2.1 El fallo exacto

```
com.mysql.cj.jdbc.exceptions.MysqlDataTruncation: Data truncation: Out of range value for column 'ndesempenio' at row 1
	at org.xamana.datos.AccesoDatos.ejecutarComando(AccesoDatos.java:122)
	at org.xamana.db.bd.crearTablaVerticalMongo(bd.java:2109)
	at org.xamana.db.bd.fragmentarVertical(bd.java:1609)
```

**Causa raíz**: la columna `fragmento.ndesempenio` es `decimal(10,2)`
(ver `SHOW CREATE TABLE Fragmento`: `` `ndesempenio` decimal(10,2) DEFAULT
NULL ``), cuyo máximo representable es `99 999 999.99` (8 dígitos
enteros). El costo del fragmento `instances_9` (`PixelData`) es
**249 097 428.0** — 9 dígitos enteros, fuera de rango. El `INSERT` que
falla es
[bd.java:2109-2111](../xamana/src/main/java/org/xamana/db/bd.java#L2109-L2111):

```java
accXamana.ejecutarComando("insert into Fragmento(nombre, id_tabla, id_sitio, noperaciones, ndesempenio, isCBIR) value ('"
        + frag.getNombre() + "', " + this.getTabla().getIdTabla()
        + ", " + id_sitio + ",0," + frag.getCosto() + ",1)");
```

Este es el mismo patrón que ya se usa para los fragmentos no-multimedia
(líneas 2114-2116 y las de los otros flujos, 502/612/684/1781/1786/1899/1904),
pero con los `AS_j` reales de esta corrida (`PixelData=525522` bytes,
18 942 documentos) el costo de cualquier fragmento multimedia va a ser
casi siempre de ese orden de magnitud, así que el problema no es propio
de esta corrida: **cualquier esquema real con un atributo multimedia de
tamaño comparable fallaría aquí**, no es un caso borde raro.

No se aplicó ningún cambio de código ni de esquema MySQL para corregir
esto — queda documentado para que el usuario decida (por ejemplo,
ampliar la columna a `decimal(14,2)` o similar, en una migración nueva,
igual que se hizo con `fragmento.isCBIR`/`atributo.pk`/`tabla.ndesempenio`
en la fase 4).

### 2.2 CSV de tiempos (parcial, hasta el fallo)

`corrida_real/salida/csv_esquema_aplicar_true.csv/transferencia_20261129-003600.csv`
(el programa trata `rutaCSVTiempos` como un directorio y escribe el CSV
con nombre `transferencia_<timestamp>.csv` dentro, igual que en las fases
anteriores):

| Fragmento | Etapa | ms | documentos | archivos | bytes |
|---|---|---|---|---|---|
| instances_1 | copia_documentos | 153 424.38 | 18 942 | 0 | 0 |
| instances_2 | copia_documentos | 3 576.08 | 18 942 | 0 | 0 |
| instances_3 | copia_documentos | 4 027.48 | 18 942 | 0 | 0 |
| instances_4 | copia_documentos | 127 717.27 | 18 942 | 0 | 0 |
| instances_5 | copia_documentos | 3 495.30 | 18 942 | 0 | 0 |
| instances_6 | copia_documentos | 169 703.02 | 18 942 | 0 | 0 |
| instances_7 | copia_documentos | 165 205.31 | 18 942 | 0 | 0 |
| instances_8 | copia_documentos | 3 077.03 | 18 942 | 0 | 0 |
| instances_9 | copia_documentos | 128 347.22 | 18 942 | 0 | 0 |
| instances_9 | copia_gridfs | 821 415.00 | 0 | 18 942 | 9 954 192 018 |
| instances_9 | verificacion_gridfs | 140 197.67 | 0 | 18 942 | 9 954 192 018 |

**Duración total hasta el fallo: 1 720.19 s ≈ 28 min 40 s** (suma de las
11 etapas; la mayor parte, 821.4 s ≈ 13.7 min, es `copia_gridfs` de
`PixelData` por WiFi — consistente con la estimación de la fase 9,
~9.27 GiB). El fallo de MySQL ocurrió **después** de `verificacion_gridfs`
de `instances_9`, es decir, después de que los 9 fragmentos (documentos y
GridFS) ya estaban copiados y verificados en Mongo; el único paso que no
llegó a completarse fue el registro de metadata de ese noveno fragmento en
MySQL, y por lo tanto tampoco el borrado del GridFS de origen en la i9 que
depende de ese registro.

---

## 3. Estado real tras el fallo (verificado, no asumido)

### 3.1 MySQL (`xamana`)

`Tabla` (id_tabla=44, id_BD=48=`pancreas_ct_tcia`) se insertó bien.
`Fragmento` tiene **8 de 9 filas** (falta `instances_9`):

| id_fragmento | nombre | id_sitio | ndesempenio |
|---|---|---|---|
| 219 | instances_1 | 37 (192.168.100.10) | 64 172.00 |
| 220 | instances_2 | 38 (192.168.100.14) | 548 714.00 |
| 221 | instances_3 | 38 (192.168.100.14) | 223 958.00 |
| 222 | instances_4 | 37 (192.168.100.10) | 478 080.00 |
| 223 | instances_5 | 38 (192.168.100.14) | 444 988.00 |
| 224 | instances_6 | 37 (192.168.100.10) | 282 944.00 |
| 225 | instances_7 | 37 (192.168.100.10) | 171 136.00 |
| 226 | instances_8 | 38 (192.168.100.14) | 379 964.00 |

`Atributo` tiene 49 filas ligadas a esos 8 fragmentos (los atributos de
cada uno más `_id`). No existe ninguna fila para `instances_9`.

### 3.2 Mongo en la i9 (192.168.100.14)

- `instances`: **18 942 documentos, con los 42 atributos de datos
  originales + `_id` intactos** (se verificó la lista completa de claves
  de un documento de muestra: nada se le quitó). El `unset` final nunca
  se ejecutó.
- `fs.files`: **18 942**, `fs.chunks`: **56 826** — sin cambios respecto
  al estado inicial de la fase 8. El GridFS de origen no se tocó.
- Colecciones nuevas creadas (copias, no movidas): `instances_2`,
  `instances_3`, `instances_5`, `instances_8` — exactamente los 4
  fragmentos que, según el esquema de esta corrida, van a la i9. Cada una
  tiene 18 942 documentos con sus atributos + `_id` (verificado con
  `countDocuments` y las claves de `instances_9`/muestras).

### 3.3 Mongo en la Ryzen (192.168.100.10), leído en solo lectura desde la i9

- Colecciones nuevas: `instances_1`, `instances_4`, `instances_6`,
  `instances_7` (los 4 fragmentos no-multimedia que van a la Ryzen) y
  **`instances_9` (PixelData)**, cada una con **18 942 documentos**.
  `instances_9` tiene exactamente las claves `_id` y `PixelData`.
- `fs.files`: **18 942**, `fs.chunks`: **56 826**, suma de `length`:
  **9 954 192 018 bytes** — idéntico al valor que pedía el usuario
  verificar como objetivo final. Es decir, **el GridFS ya está
  completamente migrado a la Ryzen**, pero como copia adicional (el de la
  i9 sigue existiendo también).

### 3.4 Verificación de los 20 SHA-256

Los 20 hashes de
[sha256_antes.json](corrida_real/salida/sha256_antes.json), recalculados
ahora contra los archivos en la Ryzen (leyendo `fs.chunks` por
`files_id`, igual método), **coinciden los 20/20**, byte a byte. La
copia de GridFS a la Ryzen es correcta e íntegra; el problema es
exclusivamente el registro de metadata en MySQL, no la transferencia de
datos.

---

## 4. Por qué me detuve y qué falta decidir

Las instrucciones del usuario para este paso eran explícitas: "Si algo
falla, DETENTE y no sigas con los pasos 4 y 5", y "no ejecutes el esquema
ni la fragmentación" fuera de lo pedido. `fragmentarVertical` reportó un
error real (no una verificación cosmética): el esquema no quedó aplicado
limpiamente, así que no se ejecutaron el Paso 4 (`ExportarEsquemaCLI`,
que de todas formas fallaría: no hay fila de `Fragmento` para
`instances_9` que exportar) ni el Paso 5 (medidor fragmentado en la i9),
que dependen de un esquema completo y consistente.

**Lo que queda pendiente de decisión del usuario, no resuelto por mí**:

1. **El bug de `ndesempenio`** (sección 2.1): decidir el tipo de columna
   correcto (p.ej. `decimal(14,2)` o más) y aplicar esa migración antes
   de reintentar.
2. **El estado intermedio actual**: hay copias completas de los 9
   fragmentos en Mongo (incluida la de PixelData/GridFS en la Ryzen,
   íntegra y verificada), pero la i9 todavía tiene la colección original
   completa y su propio GridFS sin tocar, y MySQL solo tiene 8 de 9
   fragmentos registrados. Antes de reintentar `02b`, probablemente haya
   que decidir si se reutiliza lo ya copiado o se limpia todo (las
   colecciones `instances_1..9` nuevas, más la fila `Tabla` id=44 y sus
   8 `Fragmento`/49 `Atributo`) para repetir desde cero una vez corregida
   la columna — no borré nada de esto, a la espera de esa decisión.
3. Mientras no se resuelva el punto 1, la Ryzen tiene una copia completa
   adicional de ~9.27 GiB de GridFS ocupando espacio sin que la i9 haya
   liberado el suyo.

No se intentó ningún arreglo de código ni de la base MySQL para
solucionar esto — solo se diagnosticó y se documentó, como pediste.
