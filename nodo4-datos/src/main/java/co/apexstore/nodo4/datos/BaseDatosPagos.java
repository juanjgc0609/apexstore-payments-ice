package co.apexstore.nodo4.datos;

import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.RegistroPago;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * Almacen relacional simulado en memoria. Cada unidad de trabajo se ejecuta
 * bajo un cerrojo exclusivo, de modo que las transacciones son serializables.
 * La durabilidad no se simula: los datos se pierden al detener el proceso.
 */
final class BaseDatosPagos {

    static final class FilaTransaccion {
        final RegistroPago registro;
        final long registradaEpochMs;
        EstadoPago estado;
        String referenciaExterna;
        String motivo;

        FilaTransaccion(RegistroPago registro, long registradaEpochMs) {
            this.registro = registro;
            this.registradaEpochMs = registradaEpochMs;
            this.estado = EstadoPago.PENDIENTE;
            this.referenciaExterna = "";
            this.motivo = "";
        }
    }

    final class Tablas {
        final Map<String, FilaTransaccion> transacciones = new HashMap<>();
        final Map<String, String> transaccionPorClave = new HashMap<>();
        final Map<String, EstadoPago> ordenes = new HashMap<>();
        final List<String> auditoria = new ArrayList<>();

        private Tablas() {
        }
    }

    private final ReentrantLock cerrojo = new ReentrantLock();
    private final Tablas tablas = new Tablas();

    <T> T enTransaccion(Function<Tablas, T> unidadDeTrabajo) {
        cerrojo.lock();
        try {
            return unidadDeTrabajo.apply(tablas);
        } finally {
            cerrojo.unlock();
        }
    }
}
