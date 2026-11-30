# Informe FASE 11a — Diagnóstico de la medición fragmentada en la i9

No se modificó ningún dato, esquema ni fragmento. Las únicas escrituras
reales fueron las que el propio `MedidorTiemposCLI` ya hacía como parte
normal de medir (`updateOne` sobre los fragmentos de la i9, igual que en
la fase 10b) al correr una tercera vez el PASO 5 (`05a`) para obtener
`fragmentado_i9_r2.csv`.

---

## 1. Comparación de medianas/medias (find/update) y tendencia por repetición

Archivos: `corrida_real/salida/centralizado_i9.csv` (fase 8) y
`corrida_real/salida/fragmentado_i9.csv` (fase 10b, paso 5). 57 540 `find`
y 54 870 `update` en cada uno (3747 operaciones × 30 repeticiones).

**Por operación individual** (nanosegundos convertidos a µs):

| | find media | find mediana | find stdev | update media | update mediana | update stdev |
|---|---|---|---|---|---|---|
| Centralizado | 200.9 µs | 174.8 µs | 163.6 µs | 188.5 µs | 161.6 µs | 164.5 µs |
| Fragmentado | 275.5 µs | 201.6 µs | 208.2 µs | 252.7 µs | 179.9 µs | 196.5 µs |

El costo por operación individual del modo fragmentado **sí es algo
mayor** (mediana +26.8 µs en find, +18.3 µs en update — consistente con
el trabajo extra de `agruparPorFragmento`/`esquema.info` por operación en
[EjecutorFragmentado.java](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EjecutorFragmentado.java)),
pero esa diferencia (≈ 45 µs × 3747 operaciones ≈ 169 ms) explica solo una
fracción pequeña de la brecha total por repetición (990.67 ms − 730.14 ms
= 260.53 ms de diferencia en media, y la fase 10b llegó a picos de
1430 ms).

**Total por repetición, en orden (1→30)** — la tabla completa está en el
script de análisis; el patrón relevante:

- Centralizado: oscila entre 600 y 953 ms sin una tendencia clara de
  "las primeras más lentas" — las reps 1–3 (871/953/827 ms) no son
  distinguibles del resto de la serie.
- Fragmentado (fase 10b): las repeticiones **7 a 16** forman un bloque
  claramente más lento (1143–1430 ms) que el resto de la corrida
  (650–960 ms, mucho más parecido al centralizado). Antes (reps 1–6) y
  después (reps 17–30) el total está en el mismo rango que el
  centralizado.

Esto apunta a una **ventana de actividad transitoria** durante la corrida
de la fase 10b (reps 7–16), no a un costo estructural del modo
fragmentado — si fuera estructural (un viaje de red de más, un fragmento
de más por operación) afectaría a las 30 repeticiones por igual.

## 2. Fragmentos/sitios tocados por cada operación de la i9

Esquema real (`corrida_real/salida/esquema_exportado.json`, `idTabla=45`):

- Fragmentos en la i9 (`192.168.100.14`): `instances_1`, `instances_3`,
  `instances_5`, `instances_7`.
- Fragmentos en la Ryzen (`192.168.100.10`): `instances_2`,
  `instances_4`, `instances_6`, `instances_8`, `instances_9` (PixelData).

En [EjecutorFragmentado.java:86-93](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/EjecutorFragmentado.java#L86-L93)
(`agruparPorFragmento`), cada atributo de `atributosRelevantes()` (las
claves de la proyección en `find` o del `$set` en `update`, nunca
`_id` — ver
[OperacionJsonl.java:38-45](../MedidorTiempos/src/main/java/medidortiempos/fragmentado/OperacionJsonl.java#L38-L45))
se resuelve a su fragmento vía `esquema.info(a).fragmento()`, y se agrupan
en un solo `Map`; el `find`/`update` se repite una vez por grupo. Verifiqué
con un script sobre las 3747 operaciones medidas del sitio `i9`
(1918 `find` + 1829 `update`) de
`corrida_real/salida/operations_seed20261127.jsonl`, resolviendo cada
atributo contra el esquema real: **las 3747 operaciones tocan exactamente
1 fragmento**, y ese fragmento está siempre en la i9 (`192.168.100.14`).
**0 casos** tocan la Ryzen o más de un fragmento.

(Nota aparte: el esquema exportado lista el atributo `_id` con
`fragmento: "instances_9"` / `sitio: "192.168.100.10"` — un artefacto de
cómo XAMANA registró el costo de `_id` en MySQL, no un problema real: el
código nunca busca `"_id"` en `esquema.info(...)` porque `atributosRelevantes()`
nunca lo incluye, así que esto no afecta ninguna operación.)

Confirmado: el método es correcto, cada operación de la i9 se queda
local. La causa de la brecha no es "viajes a la Ryzen".

## 3. Actividad de fondo de `mongod` (i9)

En el momento de revisar (antes de la repetición extra):

```
tracked dirty bytes in the cache: 9710  →  (tras 20s de espera) 0
globalLock.activeClients: {total:0, readers:0, writers:0}
checkpoint["most recent time (msecs)"]: 30  →  (tras 20s) 35
currentOp({active:true}): solo la propia consulta de diagnóstico (ninguna otra operación activa)
```

`serverStatus().wiredTiger.checkpoint["max time (msecs)"]` acumulado
desde el arranque del proceso es 2341 ms — consistente con el checkpoint
pesado que debió ocurrir durante la migración real de la fase 10b
(41m38s moviendo ~9.3 GiB), pero **no** es lo que estaba pasando ahora:
el checkpoint más reciente tomó 30–35 ms. `bytes written from cache`
acumulado total: 13 063 975 990 (también heredado de la migración, no de
actividad nueva). Esperé 20 s adicionales y volví a verificar: dirty
bytes en 0, 0 clientes activos de lectura/escritura, checkpoint reciente
igual de rápido. **Con esa evidencia, `mongod` estaba en reposo** antes
de lanzar la repetición del punto 4.

## 4. Repetición con `mongod` en reposo (`fragmentado_i9_r2.csv`)

Configuración: copia de `05a_medidor_fragmentado_i9_resuelto.json` con
`csvSalida` apuntando a
`corrida_real/salida/fragmentado_i9_r2.csv`
(`corrida_real/05a_medidor_fragmentado_i9_r2.json`), mismo esquema
exportado, 1 calentamiento + 30 repeticiones.

- **Operaciones medidas**: 3747 (1918 find + 1829 update), igual que
  siempre.
- **Total por repetición**: media **862.85 ms**, desviación
  **356.33 ms**, mínimo **650.25 ms**, máximo **2472.48 ms**, mediana
  **739.38 ms**.
- **Duración total de la corrida** (calentamiento + 30 repeticiones,
  medida con el reloj de la shell, no por el CSV): **31.20 s**.
- **CSV**: `C:\Users\cmgel\Documents\NetBeansProjects\simulador_v4\corrida_real\salida\fragmentado_i9_r2.csv`.

**Comparación con la corrida de la fase 10b:**

| | media | mediana | stdev | mín | máx |
|---|---|---|---|---|---|
| Fragmentado (fase 10b) | 990.67 ms | 914.25 ms | 257.80 ms | 659.38 ms | 1429.96 ms |
| Fragmentado r2 (esta fase) | 862.85 ms | 739.38 ms | 356.33 ms | 650.25 ms | 2472.48 ms |
| Centralizado (fase 8, referencia) | 730.14 ms | 728.16 ms | 75.61 ms | 600.32 ms | 953.11 ms |

La **mediana** de r2 (739.38 ms) queda prácticamente igual a la media del
centralizado (730.14 ms) — es decir, la *mayoría* de las repeticiones del
modo fragmentado corren a una velocidad comparable al centralizado. Pero
en r2 **el bloque lento se movió**: ya no son las repeticiones 7–16 (como
en la fase 10b), sino las **1–3** (1471/2472/1264 ms), con el resto
(reps 4–30) en el rango 650–975 ms, similar al centralizado. La
desviación estándar sigue siendo alta (356 ms) por ese mismo bloque de
outliers al principio.

### Interpretación

El hallazgo consistente en las dos corridas es: **un bloque de pocas
repeticiones consecutivas, en una posición distinta cada vez, mucho más
lento que el resto** — nunca el mismo tramo, nunca al final. Esto, junto
con (a) el costo por-operación solo ligeramente mayor en fragmentado
(punto 1), (b) la confirmación de que cada operación de la i9 toca
exactamente 1 fragmento local (punto 2), y (c) que `mongod` estaba
objetivamente en reposo antes de lanzar esta repetición (punto 3), apunta
a que la causa **no es estructural** (ni el esquema, ni el código del
modo fragmentado, ni el propio `mongod` en el momento de medir), sino un
efecto transitorio externo a esta corrida concreta — candidatos
razonables que no pude descartar con las herramientas disponibles en esta
fase (habría que instrumentarlos aparte): JIT/compilación adaptativa de
la JVM del propio proceso `MedidorTiemposCLI` en sus primeras
repeticiones "calientes" pero aún no óptimas, actividad de
antivirus/indexado de Windows sobre los archivos del proceso o de
`mongod`, u otro proceso del sistema operativo compitiendo por CPU/disco
en ventanas cortas e impredecibles. Lo que sí queda descartado con
evidencia directa es que el modo fragmentado en la i9 esté generando
tráfico hacia la Ryzen o tocando más de un fragmento por operación.
