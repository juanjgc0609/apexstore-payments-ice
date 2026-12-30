package co.apexstore.nodo3.pasarelas;

import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.INotificacionPagoPrx;
import co.apexstore.contratos.SolicitudCobro;
import com.zeroc.Ice.Logger;

import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Debito bancario simulado. La referencia opaca identifica la autorizacion
 * bancaria ("pse_..."); "pse_cancelado" simula que el usuario cancela en su banco.
 */
final class EstrategiaPSE extends EstrategiaSimulada {

    EstrategiaPSE(String credencial, INotificacionPagoPrx receptor, ScheduledExecutorService planificador,
                  long latenciaMs, long caidaMs, Logger bitacora) {
        super("PSE", credencial, receptor, planificador, latenciaMs, caidaMs, bitacora);
    }

    @Override
    protected String motivoDeRechazoInmediato(SolicitudCobro solicitud) {
        if (!solicitud.referenciaMedio.startsWith("pse_")) {
            return "referencia bancaria no reconocida";
        }
        if (!"COP".equals(solicitud.monto.moneda)) {
            return "moneda no admitida para debito bancario: " + solicitud.monto.moneda;
        }
        return null;
    }

    @Override
    protected Desenlace resolver(SolicitudCobro solicitud) {
        if (solicitud.referenciaMedio.startsWith("pse_cancelado")) {
            return new Desenlace(EstadoPago.RECHAZADA, "transferencia cancelada en el banco");
        }
        return new Desenlace(EstadoPago.APROBADA, "");
    }

    @Override
    protected String nuevaReferenciaExterna() {
        return "CUS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
