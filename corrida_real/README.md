# Corrida real — preparación (fase 7, parte 5)

Estos archivos **no se ejecutaron**: son plantillas listas para la
corrida real sobre `pancreas_ct_tcia` (18 942 documentos), con `192.168.100.14` e
`192.168.100.10` como marcadores a reemplazar por las direcciones reales antes
de correr nada. Siguen el mismo flujo probado en `pancreas_test` en el
informe de esta fase (`simulquery_v5_informe_7.md`, Parte 4), con
`nOperations=10000` y reparto 7500/2500 en vez de 2000/75-25.

## Orden exacto y en qué máquina va cada paso

0. **Respaldos** (`06_comandos_respaldo.txt`) — en la **i9**, antes de
   tocar nada: `mongodump` de `pancreas_ct_tcia` y `mysqldump` de
   `xamana`.

1. **Generar el log de SimulQUERY v5** (`01_simulquery_v5_config.json`)
   — en la **i9** (o cualquier máquina con acceso de **solo lectura** al
   Mongo de la i9; el generador nunca escribe en `pancreas_ct_tcia`, solo
   lee el esquema real y los `_id` existentes):

   ```
   java -cp <classpath> com.simulador.v5.SimulQueryV5 01_simulquery_v5_config.json <directorioSalida>
   ```

   Produce `mongod_seed20261127.log`, `operations_seed20261127.jsonl` y
   `run_seed20261127.json`.

2. **Medidor centralizado, ANTES de fragmentar** — primero en la **i9**
   (`03a_medidor_centralizado_i9.json`), después en la **Ryzen**
   (`03b_medidor_centralizado_ryzen.json`). Ambos leen/escriben
   `pancreas_ct_tcia.instances` tal cual, sin fragmentar. **Importante**:
   si esto se corre después del paso 02b, el centralizado ya no tiene
   sentido (la colección original queda solo con `_id` tras
   `fragmentarVertical`) — por eso va antes, igual que en la prueba de
   `pancreas_test`.

3. **Generar y aplicar el esquema** — en la **i9** (necesita el MySQL
   local de XAMANA):

   a. `02a_esquemaVerticalMongoCLI_aplicar_false.json` (`aplicar=false`):
      revisar el reporte. **Si da más de 12 fragmentos o alguno queda
      vacío, DETENERSE aquí** (no seguir a 3b ni a los pasos 4-5), igual
      que exige la fase 7 para `pancreas_test`.
   b. Si el esquema es aceptable, `02b_esquemaVerticalMongoCLI_aplicar_true.json`
      (`aplicar=true`): mueve de verdad los datos de `pancreas_ct_tcia`.
      Anotar el `id_tabla` que reporta MySQL (`Tabla.id_tabla` del INSERT
      que hace `guardarDatos`) — lo necesita el paso 4.

4. **Exportar el esquema aplicado a JSON** — en la **i9**
   (`04_exportar_esquema.json`, con el `idTabla` del paso 3b):

   ```
   java -cp <classpath> medidortiempos.fragmentado.ExportarEsquemaCLI 04_exportar_esquema.json esquema_exportado.json
   ```

   Copiar `esquema_exportado.json` a la Ryzen (USB, `scp`, recurso
   compartido de solo lectura) antes del paso 5b. Esta es la razón por la
   que existe: la Ryzen nunca necesita abrir el MySQL de la i9 a la red
   (fase 7, parte 3).

5. **Medidor fragmentado** — primero en la **i9**
   (`05a_medidor_fragmentado_i9.json`, con `esquemaArchivo` apuntando al
   JSON del paso 4), después en la **Ryzen**
   (`05b_medidor_fragmentado_ryzen.json`, con la copia local de ese mismo
   JSON).

## Notas

- Todas las rutas `RUTA_...`, `192.168.100.14`, `192.168.100.10` e `ID_TABLA_...` son
  marcadores: sustituir antes de ejecutar.
- Los tamaños `AS_j` de `02a`/`02b` son los mismos recuperados en la fase
  5 (`simulquery_v5_informe_5.md`, sección 3.2); si el administrador da
  valores distintos para la corrida real, actualizar ese bloque.
- `30` repeticiones en los medidores (`03a/03b/05a/05b`), como pidió el
  usuario para la corrida real (en `pancreas_test` se usaron 2, solo para
  probar el flujo).
- El paso 2 (centralizado) y el paso 5 (fragmentado) usan el mismo
  `operations_seed20261127.jsonl` del paso 1: no se regenera el log entre
  medio.
