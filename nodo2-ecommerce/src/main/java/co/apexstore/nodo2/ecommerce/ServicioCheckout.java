package co.apexstore.nodo2.ecommerce;

import co.apexstore.contratos.ClaveIdempotenciaEnConflicto;
import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.IGestionCompras;
import co.apexstore.contratos.IProcesamientoPagosPrx;
import co.apexstore.contratos.MedioPagoNoSoportado;
import co.apexstore.contratos.OrdenNoEncontrada;
import co.apexstore.contratos.ReciboOrden;
import co.apexstore.contratos.SolicitudCompra;
import co.apexstore.contratos.SolicitudInvalida;
import com.zeroc.Ice.Current;

/**
 * Fachada expuesta a los clientes. Valida la solicitud de compra y delega el
 * cobro en el procesamiento de pagos; no conoce pasarelas ni persistencia.
 */
final class ServicioCheckout implements IGestionCompras {

    private final IProcesamientoPagosPrx procesamiento;

    ServicioCheckout(IProcesamientoPagosPrx procesamiento) {
        this.procesamiento = procesamiento;
    }

    @Override
    public ReciboOrden iniciarCompra(SolicitudCompra solicitud, Current current)
            throws SolicitudInvalida, MedioPagoNoSoportado, ClaveIdempotenciaEnConflicto {
        validar(solicitud);
        return procesamiento.iniciarPago(solicitud);
    }

    @Override
    public EstadoPago consultarEstadoOrden(String idOrden, Current current) throws OrdenNoEncontrada {
        return procesamiento.consultarEstado(idOrden);
    }

    private static void validar(SolicitudCompra solicitud) throws SolicitudInvalida {
        if (solicitud.claveIdempotencia.isBlank()) {
            throw new SolicitudInvalida("la clave de idempotencia es obligatoria");
        }
        if (solicitud.medioPago.isBlank()) {
            throw new SolicitudInvalida("el medio de pago es obligatorio");
        }
        if (solicitud.referenciaMedio.isBlank()) {
            throw new SolicitudInvalida("la referencia del medio de pago es obligatoria");
        }
        if (solicitud.monto.valorUnidadMenor <= 0) {
            throw new SolicitudInvalida("el monto debe ser positivo");
        }
        if (solicitud.monto.moneda.isBlank()) {
            throw new SolicitudInvalida("la moneda es obligatoria");
        }
        if (solicitud.items.length == 0) {
            throw new SolicitudInvalida("la compra no contiene articulos");
        }
    }
}
