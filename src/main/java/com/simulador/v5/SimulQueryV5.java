package com.simulador.v5;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Punto de entrada por línea de comandos de SimulQUERY v5. La UI web de
 * v4 (SimuladorBean/BD) no se toca; esta es una vía adicional.
 *
 * Uso: java -cp ... com.simulador.v5.SimulQueryV5 config.json [directorioSalida]
 */
public class SimulQueryV5 {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Uso: SimulQueryV5 <config.json> [directorioSalida]");
            System.exit(1);
        }
        Path rutaConfig = Paths.get(args[0]);
        Path outDir = args.length >= 2 ? Paths.get(args[1]) : Paths.get(".");

        V5Config cfg = V5Config.cargarDesdeArchivo(rutaConfig);
        GeneradorV5 generador = new GeneradorV5(cfg);
        generador.ejecutar(outDir);
    }
}
