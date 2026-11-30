package com.simulador.v5;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.bson.types.ObjectId;

/**
 * Toda la aleatoriedad de SimulQUERY v5 pasa por aquí, y todo aquí pasa
 * por el único java.util.Random(seed) recibido al construir el objeto
 * (nunca Math.random() ni UUID.randomUUID(), para que la corrida sea
 * reproducible byte a byte con la misma semilla).
 */
public class AleatorioV5 {

    private final Random rnd;
    private long relojMillis;

    public AleatorioV5(long seed) {
        this.rnd = new Random(seed);
        // Reloj base fijo (no el real del sistema): si se usara
        // System.currentTimeMillis() dos corridas con la misma semilla
        // generarían timestamps distintos y las salidas no serían
        // idénticas byte a byte.
        this.relojMillis = 1_700_000_000_000L;
    }

    public Random base() {
        return rnd;
    }

    public int enteroEntre(int minimoInclusive, int maximoInclusive) {
        return minimoInclusive + rnd.nextInt(maximoInclusive - minimoInclusive + 1);
    }

    /**
     * Avanza el reloj simulado una cantidad pseudoaleatoria de milisegundos
     * y devuelve la marca de tiempo en el mismo formato que usaba v4
     * (fecha().trim() de GeneradorLogUtil), pero determinista.
     */
    public String siguienteFecha() {
        relojMillis += 1 + rnd.nextInt(500);
        Date d = new Date(relojMillis);
        SimpleDateFormat dt = new SimpleDateFormat("yyyy-MM-dd");
        SimpleDateFormat dt2 = new SimpleDateFormat("HH:mm:ss.SSS");
        return dt.format(d) + "T" + dt2.format(d) + "Z";
    }

    /**
     * UUID generado a partir del Random de la semilla (no
     * UUID.randomUUID()), para que sea reproducible.
     */
    public String uuid() {
        return new UUID(rnd.nextLong(), rnd.nextLong()).toString();
    }

    public ObjectId objectIdSintetico() {
        byte[] b = new byte[12];
        rnd.nextBytes(b);
        return new ObjectId(b);
    }

    /**
     * Valor sintético para el campo nuevo de un insert o el $set de un
     * update, según la categoría de tipo de TraductorTipoDato (igual
     * criterio que v4, pero sacando todo del Random de la semilla).
     */
    public Object valorSintetico(int tipo) {
        switch (tipo) {
            case 1: // numérico
                return 1 + rnd.nextInt(25);
            case 2: // fecha
                relojMillis += 1 + rnd.nextInt(86_400_000);
                return new Date(relojMillis);
            case 4: // ObjectId
                return objectIdSintetico();
            case 5: { // array: un par de valores numéricos sintéticos
                List<Double> arr = new ArrayList<>();
                int n = 2 + rnd.nextInt(2);
                for (int i = 0; i < n; i++) {
                    arr.add(Math.round(rnd.nextDouble() * 1000.0) / 100.0);
                }
                return arr;
            }
            default: // string, bool, null, object
                return uuid();
        }
    }

    /**
     * Elige k elementos sin repetición de "candidatos", con las
     * probabilidades ponderadas: los de "preferidos" pesan "pesoPreferido"
     * y el resto peso 1. Orden de "candidatos" fijo (lista ya ordenada de
     * forma determinista) para que el resultado solo dependa del estado
     * del Random.
     */
    public List<String> muestreoPonderadoSinReemplazo(List<String> candidatos,
            java.util.Set<String> preferidos, double pesoPreferido, int k) {
        List<String> disponibles = new ArrayList<>(candidatos);
        List<String> resultado = new ArrayList<>();
        int total = Math.min(k, disponibles.size());
        for (int paso = 0; paso < total; paso++) {
            double pesoTotal = 0.0;
            double[] pesos = new double[disponibles.size()];
            for (int i = 0; i < disponibles.size(); i++) {
                pesos[i] = preferidos.contains(disponibles.get(i)) ? pesoPreferido : 1.0;
                pesoTotal += pesos[i];
            }
            double r = rnd.nextDouble() * pesoTotal;
            double acumulado = 0.0;
            int elegido = disponibles.size() - 1;
            for (int i = 0; i < disponibles.size(); i++) {
                acumulado += pesos[i];
                if (r < acumulado) {
                    elegido = i;
                    break;
                }
            }
            resultado.add(disponibles.remove(elegido));
        }
        return resultado;
    }

    public int nextInt(int bound) {
        return rnd.nextInt(bound);
    }

    public double nextDouble() {
        return rnd.nextDouble();
    }
}
