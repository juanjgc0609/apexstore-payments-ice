package co.apexstore.nodo2.ecommerce;

import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.INotificacionPago;
import co.apexstore.contratos.IResolucionPagosPrx;
import co.apexstore.contratos.NotificacionRechazada;
import co.apexstore.contratos.ResultadoCobro;
import com.zeroc.Ice.Current;

import java.util.Map;

/**
 * Adaptador de entrada para los callbacks de las pasarelas. Verifica el origen
 * y la forma del mensaje y lo entrega al contexto; no decide estados ni accede
 * a la persistencia.
 */
final class ReceptorNotificacionesPago implements INotificacionPago {

    private final Map<String, String> credencialPorPasarela;
    private final IResolucionPagosPrx resolucion;

    ReceptorNotificacionesPago(Map<String, String> credencialPorPasarela, IResolucionPagosPrx resolucion) {
        this.credencialPorPasarela = credencialPorPasarela;
        this.resolucion = resolucion;
    }

    @Override
    public void notificarResultado(ResultadoCobro resultado, Current current) throws NotificacionRechazada {
        verificarOrigen(current.ctx, resultado);
        verificarForma(resultado);
        resolucion.resolverPago(resultado);
    }

    private void verificarOrigen(Map<String, String> contexto, ResultadoCobro resultado)
            throws NotificacionRechazada {
        String pasarela = contexto.get("pasarela");
        String credencial = contexto.get("credencial");
        String esperada = pasarela == null ? null : credencialPorPasarela.get(pasarela);
        if (esperada == null || esperada.isEmpty() || !esperada.equals(credencial)) {
            throw new NotificacionRechazada("origen no autenticado");
        }
        if (!pasarela.equals(resultado.medioPago)) {
            throw new NotificacionRechazada("la pasarela autenticada no es la emisora del resultado");
        }
    }

    private static void verificarForma(ResultadoCobro resultado) throws NotificacionRechazada {
        if (resultado.idTransaccion.isBlank() || resultado.claveIdempotencia.isBlank()) {
            throw new NotificacionRechazada("faltan identificadores de la transaccion");
        }
        if (resultado.estado == EstadoPago.PENDIENTE) {
            throw new NotificacionRechazada("el resultado debe ser un estado final");
        }
        if (resultado.monto.valorUnidadMenor <= 0 || resultado.monto.moneda.isBlank()) {
            throw new NotificacionRechazada("monto invalido");
        }
    }
}
