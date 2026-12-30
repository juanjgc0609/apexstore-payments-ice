package co.apexstore.nodo3.pasarelas;

import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.INotificacionPagoPrx;
import co.apexstore.contratos.SolicitudCobro;
import com.zeroc.Ice.Logger;

import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Cobro con tarjeta simulado. La referencia opaca es un token de tarjeta
 * ("tok_..."); el token "tok_sinfondos" produce un rechazo del emisor.
 */
final class EstrategiaStripe extends EstrategiaSimulada {

    EstrategiaStripe(String credencial, INotificacionPagoPrx receptor, ScheduledExecutorService planificador,
                     long latenciaMs, long caidaMs, Logger bitacora) {
        super("STRIPE", credencial, receptor, planificador, latenciaMs, caidaMs, bitacora);
    }

    @Override
    protected String motivoDeRechazoInmediato(SolicitudCobro solicitud) {
        if (!solicitud.referenciaMedio.startsWith("tok_")) {
            return "token de tarjeta no reconocido";
        }
        if (!"USD".equals(solicitud.monto.moneda)) {
            return "moneda no admitida para tarjeta: " + solicitud.monto.moneda;
        }
        return null;
    }

    @Override
    protected Desenlace resolver(SolicitudCobro solicitud) {
        if (solicitud.referenciaMedio.startsWith("tok_sinfondos")) {
            return new Desenlace(EstadoPago.RECHAZADA, "fondos insuficientes");
        }
        return new Desenlace(EstadoPago.APROBADA, "");
    }

    @Override
    protected String nuevaReferenciaExterna() {
        return "ch_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
