package co.apexstore.nodo2.ecommerce;

import co.apexstore.contratos.AcuseCobro;
import co.apexstore.contratos.CobroNoEncontrado;
import co.apexstore.contratos.IPasarelaPagoPrx;
import co.apexstore.contratos.ResultadoCobro;
import co.apexstore.contratos.SolicitudCobro;
import com.zeroc.Ice.LocalException;

import java.util.Optional;

/**
 * Acceso del contexto a una implementacion de IPasarelaPago, con timeout por
 * invocacion y aislamiento de fallos. El contexto no conoce el tipo concreto
 * de la estrategia que hay detras del proxy.
 */
final class CanalPasarela {

    enum Tipo { ACEPTADO, RECHAZADO, NO_DESPACHADO, INCIERTO }

    static final class Despacho {
        final Tipo tipo;
        final String motivo;

        Despacho(Tipo tipo, String motivo) {
            this.tipo = tipo;
            this.motivo = motivo;
        }
    }

    private final IPasarelaPagoPrx pasarela;
    private final GuardiaPasarela guardia;

    CanalPasarela(IPasarelaPagoPrx pasarela, int timeoutMs, GuardiaPasarela guardia) {
        this.pasarela = pasarela.ice_invocationTimeout(timeoutMs);
        this.guardia = guardia;
    }

    Despacho despachar(SolicitudCobro solicitud) {
        Optional<String> bloqueo = guardia.adquirir();
        if (bloqueo.isPresent()) {
            return new Despacho(Tipo.NO_DESPACHADO, bloqueo.get());
        }
        try {
            AcuseCobro acuse = pasarela.iniciarCobro(solicitud);
            guardia.liberar(true);
            return acuse.aceptado
                    ? new Despacho(Tipo.ACEPTADO, "")
                    : new Despacho(Tipo.RECHAZADO, acuse.motivo);
        } catch (LocalException e) {
            guardia.liberar(false);
            return new Despacho(Tipo.INCIERTO, e.ice_id());
        }
    }

    /**
     * La consulta no pasa por la guardia: la conciliacion debe poder preguntar
     * por un cobro aunque el circuito de despacho este abierto. Queda acotada
     * por el timeout de invocacion.
     */
    ResultadoCobro consultar(String idTransaccion) throws CobroNoEncontrado {
        return pasarela.consultarCobro(idTransaccion);
    }
}
