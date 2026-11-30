# Configuración de red de MongoDB en la i9 (192.168.100.14)

Objetivo: que el `mongod` de esta máquina acepte conexiones desde la Ryzen
(192.168.100.10), sin tocar ninguna base de datos ni su contenido. Todo lo
de abajo se ejecutó en PowerShell elevado (Administrador), excepto las dos
verificaciones finales con `mongosh`, que no requieren elevación.

## 1. Qué se cambió

**Archivo**: `C:\Program Files\MongoDB\Server\8.0\bin\mongod.cfg`

**Respaldo** (hecho antes de tocar nada):
`C:\Program Files\MongoDB\Server\8.0\bin\mongod.cfg.respaldo-20261128-232258`

**Cambio** (una sola línea, resto del archivo idéntico, misma sangría YAML
de dos espacios):

```diff
 net:
   port: 27017
-  bindIp: 127.0.0.1
+  bindIp: "127.0.0.1,192.168.100.14"
```

Ningún otro valor del archivo (rutas de datos, log, etc.) se modificó.

**Servicio de Windows**: se reinició el servicio `MongoDB`. No hizo falta
restaurar el respaldo — arrancó bien al primer intento.

**Firewall de Windows**: no existía ninguna regla previa para el puerto
27017 (`Get-NetFirewallRule -DisplayName "*27017*"` no devolvió nada). Se
creó una regla nueva de entrada:

| Campo | Valor |
|---|---|
| DisplayName | `MongoDB desde Ryzen` |
| Direction | Inbound |
| Protocol | TCP |
| LocalPort | 27017 |
| RemoteAddress | 192.168.100.10 |
| Action | Allow |
| Enabled | True |
| Profile | Any |

No se tocó ninguna base de datos, colección ni documento en ningún momento
de este procedimiento.

## 2. Resultado de cada verificación

| Verificación | Resultado |
|---|---|
| Servicio `MongoDB` tras reiniciar | **Running** |
| `Get-NetTCPConnection -LocalPort 27017 -State Listen` | `127.0.0.1:27017` y `192.168.100.14:27017`, ambos en estado Listen |
| `mongosh "mongodb://192.168.100.14:27017"` → `ping` | `{ ok: 1 }` |
| `mongosh "mongodb://192.168.100.10:27017"` → `ping` desde la i9 | **Falla**: `MongoNetworkError: connect ECONNREFUSED 192.168.100.10:27017` (esperado — la Ryzen todavía no está configurada; se resuelve aparte, como anticipó el usuario) |

## 3. Cómo revertir

```powershell
# 1. Restaurar el bindIp original
Copy-Item -Path "C:\Program Files\MongoDB\Server\8.0\bin\mongod.cfg.respaldo-20261128-232258" `
          -Destination "C:\Program Files\MongoDB\Server\8.0\bin\mongod.cfg" -Force
Restart-Service -Name MongoDB

# 2. Quitar la regla de firewall
Remove-NetFirewallRule -DisplayName "MongoDB desde Ryzen"
```

Después de estos dos pasos, `mongod` vuelve a escuchar solo en
`127.0.0.1:27017` y no queda ninguna regla de entrada para el puerto 27017.
