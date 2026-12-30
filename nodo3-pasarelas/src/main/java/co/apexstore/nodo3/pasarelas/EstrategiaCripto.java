package co.apexstore.nodo3.pasarelas;

import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.INotificacionPagoPrx;
import co.apexstore.contratos.SolicitudCobro;
import com.zeroc.Ice.Logger;

import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Cobro en criptomoneda simulado. La referencia opaca es la direccion de la
 * billetera pagadora ("bc1..."); "bc1sinpago" simula que la ventana de pago
 * vence sin que la red confirme la transferencia.
 */
final class EstrategiaCripto extends EstrategiaSimulada {

    EstrategiaCripto(String credencial, INotificacionPagoPrx receptor, ScheduledExecutorService planificador,
                     long latenciaMs, long caidaMs, Logger bitacora) {
        super("CRIPTO", credencial, receptor, planificador, latenciaMs, caidaMs, bitacora);
    }

    @Override
    protected String motivoDeRechazoInmediato(SolicitudCobro solicitud) {
        if (!solicitud.referenciaMedio.startsWith("bc1")) {
            return "direccion de billetera no reconocida";
        }
        if (!"BTC".equals(solicitud.monto.moneda)) {
            return "moneda no admitida para criptomoneda: " + solicitud.monto.moneda;
        }
        return null;
    }

    @Override
    protected Desenlace resolver(SolicitudCobro solicitud) {
        if (solicitud.referenciaMedio.startsWith("bc1sinpago")) {
            return new Desenlace(EstadoPago.EXPIRADA, "ventana de pago vencida sin confirmaciones");
        }
        return new Desenlace(EstadoPago.APROBADA, "");
    }

    @Override
    protected String nuevaReferenciaExterna() {
        return (UUID.randomUUID().toString() + UUID.randomUUID().toString()).replace("-", "");
    }
}
