package co.apexstore.nodo3.pasarelas;

import co.apexstore.contratos.AcuseCobro;
import co.apexstore.contratos.CobroNoEncontrado;
import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.INotificacionPagoPrx;
import co.apexstore.contratos.IPasarelaPago;
import co.apexstore.contratos.NotificacionRechazada;
import co.apexstore.contratos.ResultadoCobro;
import co.apexstore.contratos.SolicitudCobro;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.LocalException;
import com.zeroc.Ice.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Comportamiento comun de las pasarelas simuladas. Ninguna subclase se conecta
 * a un servicio financiero real: el desenlace de cada cobro se decide a partir
 * de la referencia opaca del medio de pago.
 *
 * Sufijos de inyeccion de fallos reconocidos en la referencia:
 *   #caida        la pasarela tarda en responder y no registra el cobro
 *   #duplicado    la notificacion del resultado se entrega dos veces
 *   #sincallback  el cobro se resuelve pero la notificacion nunca se envia
 */
abstract class EstrategiaSimulada implements IPasarelaPago {

    static final class Desenlace {
        final EstadoPago estado;
        final String motivo;

        Desenlace(EstadoPago estado, String motivo) {
            this.estado = estado;
            this.motivo = motivo;
        }
    }

    private static final int REINTENTOS_NOTIFICACION = 4;
    private static final long ESPERA_INICIAL_REINTENTO_MS = 200;

    private final String medioPago;
    private final Map<String, String> credenciales;
    private final INotificacionPagoPrx receptor;
    private final ScheduledExecutorService planificador;
    private final long latenciaMs;
    private final long caidaMs;
    private final Logger bitacora;
    private final Map<String, ResultadoCobro> cobros = new ConcurrentHashMap<>();

    EstrategiaSimulada(String medioPago, String credencial, INotificacionPagoPrx receptor,
                       ScheduledExecutorService planificador, long latenciaMs, long caidaMs,
                       Logger bitacora) {
        this.medioPago = medioPago;
        this.receptor = receptor;
        this.planificador = planificador;
        this.latenciaMs = latenciaMs;
        this.caidaMs = caidaMs;
        this.bitacora = bitacora;
        this.credenciales = new HashMap<>();
        this.credenciales.put("pasarela", medioPago);
        this.credenciales.put("credencial", credencial);
    }

    protected abstract String motivoDeRechazoInmediato(SolicitudCobro solicitud);

    protected abstract Desenlace resolver(SolicitudCobro solicitud);

    protected abstract String nuevaReferenciaExterna();

    @Override
    public AcuseCobro iniciarCobro(SolicitudCobro solicitud, Current current) {
        if (solicitud.referenciaMedio.endsWith("#caida")) {
            dormir(caidaMs);
            return new AcuseCobro(solicitud.idTransaccion, false, "pasarela sin servicio");
        }
        String rechazo = motivoDeRechazoInmediato(solicitud);
        if (rechazo != null) {
            traza("cobro " + solicitud.idTransaccion + " no aceptado: " + rechazo);
            return new AcuseCobro(solicitud.idTransaccion, false, rechazo);
        }
        ResultadoCobro enCurso = new ResultadoCobro(solicitud.idTransaccion, solicitud.claveIdempotencia,
                medioPago, EstadoPago.PENDIENTE, solicitud.monto, "", "");
        if (cobros.putIfAbsent(solicitud.idTransaccion, enCurso) != null) {
            return new AcuseCobro(solicitud.idTransaccion, true, "cobro ya registrado");
        }
        planificador.schedule(() -> completar(solicitud), latenciaMs, TimeUnit.MILLISECONDS);
        traza("cobro " + solicitud.idTransaccion + " aceptado");
        return new AcuseCobro(solicitud.idTransaccion, true, "");
    }

    @Override
    public ResultadoCobro consultarCobro(String idTransaccion, Current current) throws CobroNoEncontrado {
        ResultadoCobro cobro = cobros.get(idTransaccion);
        if (cobro == null) {
            throw new CobroNoEncontrado(idTransaccion);
        }
        return cobro;
    }

    private void completar(SolicitudCobro solicitud) {
        Desenlace desenlace = resolver(solicitud);
        ResultadoCobro resultado = new ResultadoCobro(solicitud.idTransaccion, solicitud.claveIdempotencia,
                medioPago, desenlace.estado, solicitud.monto, nuevaReferenciaExterna(), desenlace.motivo);
        cobros.put(solicitud.idTransaccion, resultado);
        traza("cobro " + solicitud.idTransaccion + " resuelto como " + desenlace.estado);

        if (solicitud.referenciaMedio.endsWith("#sincallback")) {
            return;
        }
        notificar(resultado, 1);
        if (solicitud.referenciaMedio.endsWith("#duplicado")) {
            notificar(resultado, 1);
        }
    }

    private void notificar(ResultadoCobro resultado, int intento) {
        try {
            receptor.notificarResultado(resultado, credenciales);
        } catch (NotificacionRechazada e) {
            traza("notificacion de " + resultado.idTransaccion + " rechazada: " + e.motivo);
        } catch (LocalException e) {
            if (intento >= REINTENTOS_NOTIFICACION) {
                traza("notificacion de " + resultado.idTransaccion + " abandonada tras "
                        + intento + " intentos; queda disponible por consultarCobro");
                return;
            }
            long espera = ESPERA_INICIAL_REINTENTO_MS << (intento - 1);
            planificador.schedule(() -> notificar(resultado, intento + 1), espera, TimeUnit.MILLISECONDS);
        }
    }

    private void traza(String mensaje) {
        bitacora.trace("Pasarela" + medioPago, mensaje);
    }

    private static void dormir(long milisegundos) {
        try {
            Thread.sleep(milisegundos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
