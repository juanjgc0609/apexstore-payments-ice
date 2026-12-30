package co.apexstore.nodo2.ecommerce;

import java.util.Optional;
import java.util.concurrent.Semaphore;

/**
 * Aisla una pasarela como dominio de fallo independiente: limita las
 * invocaciones simultaneas (bulkhead) y corta el trafico tras fallos
 * consecutivos (circuit breaker).
 */
final class GuardiaPasarela {

    private enum Circuito { CERRADO, ABIERTO, SEMIABIERTO }

    private final Semaphore cupos;
    private final int umbralFallos;
    private final long esperaMs;

    private Circuito circuito = Circuito.CERRADO;
    private int fallosConsecutivos;
    private long abiertoDesdeMs;
    private boolean pruebaEnCurso;

    GuardiaPasarela(int cupos, int umbralFallos, long esperaMs) {
        this.cupos = new Semaphore(cupos);
        this.umbralFallos = umbralFallos;
        this.esperaMs = esperaMs;
    }

    /** Devuelve vacio si la invocacion puede proceder, o el motivo del bloqueo. */
    synchronized Optional<String> adquirir() {
        if (circuito == Circuito.ABIERTO) {
            if (System.currentTimeMillis() - abiertoDesdeMs < esperaMs) {
                return Optional.of("circuito abierto: pasarela temporalmente no disponible");
            }
            circuito = Circuito.SEMIABIERTO;
            pruebaEnCurso = false;
        }
        if (circuito == Circuito.SEMIABIERTO && pruebaEnCurso) {
            return Optional.of("pasarela en verificacion de recuperacion");
        }
        if (!cupos.tryAcquire()) {
            return Optional.of("capacidad reservada para la pasarela agotada");
        }
        if (circuito == Circuito.SEMIABIERTO) {
            pruebaEnCurso = true;
        }
        return Optional.empty();
    }

    synchronized void liberar(boolean exito) {
        cupos.release();
        pruebaEnCurso = false;
        if (exito) {
            fallosConsecutivos = 0;
            circuito = Circuito.CERRADO;
            return;
        }
        fallosConsecutivos++;
        if (circuito == Circuito.SEMIABIERTO || fallosConsecutivos >= umbralFallos) {
            circuito = Circuito.ABIERTO;
            abiertoDesdeMs = System.currentTimeMillis();
        }
    }
}
