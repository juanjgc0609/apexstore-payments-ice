package co.apexstore.nodo2.ecommerce;

import co.apexstore.contratos.ClaveIdempotenciaEnConflicto;
import co.apexstore.contratos.CobroNoEncontrado;
import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.IProcesamientoPagos;
import co.apexstore.contratos.IRepositorioPagosPrx;
import co.apexstore.contratos.IResolucionPagos;
import co.apexstore.contratos.MedioPagoNoSoportado;
import co.apexstore.contratos.OrdenNoEncontrada;
import co.apexstore.contratos.ReciboOrden;
import co.apexstore.contratos.RegistroPago;
import co.apexstore.contratos.RespuestaRegistro;
import co.apexstore.contratos.ResultadoAplicacion;
import co.apexstore.contratos.ResultadoCobro;
import co.apexstore.contratos.ResultadoRegistro;
import co.apexstore.contratos.SolicitudCobro;
import co.apexstore.contratos.SolicitudCompra;
import co.apexstore.nodo2.ecommerce.CanalPasarela.Despacho;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.LocalException;
import com.zeroc.Ice.Logger;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Contexto del patron Strategy y unico dueno de la maquina de estados del
 * pago. Selecciona la estrategia en ejecucion a partir del medio de pago,
 * despacha el cobro, resuelve los resultados y concilia los pagos pendientes.
 */
final class ProcesadorPagosContexto {

    private static final String CATEGORIA = "ProcesadorPagosContexto";

    private final Map<String, CanalPasarela> pasarelasPorMedio;
    private final IRepositorioPagosPrx repositorio;
    private final long antiguedadConciliacionMs;
    private final Logger bitacora;

    ProcesadorPagosContexto(Map<String, CanalPasarela> pasarelasPorMedio, IRepositorioPagosPrx repositorio,
                            long antiguedadConciliacionMs, Logger bitacora) {
        this.pasarelasPorMedio = pasarelasPorMedio;
        this.repositorio = repositorio;
        this.antiguedadConciliacionMs = antiguedadConciliacionMs;
        this.bitacora = bitacora;
    }

    IProcesamientoPagos puertoProcesamiento() {
        return new IProcesamientoPagos() {
            @Override
            public ReciboOrden iniciarPago(SolicitudCompra solicitud, Current current)
                    throws MedioPagoNoSoportado, ClaveIdempotenciaEnConflicto {
                return ProcesadorPagosContexto.this.iniciarPago(solicitud);
            }

            @Override
            public EstadoPago consultarEstado(String idOrden, Current current) throws OrdenNoEncontrada {
                return repositorio.consultarEstado(idOrden);
            }
        };
    }

    IResolucionPagos puertoResolucion() {
        return (resultado, current) -> resolver(resultado, "notificacion");
    }

    private ReciboOrden iniciarPago(SolicitudCompra solicitud)
            throws MedioPagoNoSoportado, ClaveIdempotenciaEnConflicto {
        CanalPasarela canal = pasarelasPorMedio.get(solicitud.medioPago);
        if (canal == null) {
            throw new MedioPagoNoSoportado(solicitud.medioPago);
        }

        RegistroPago registro = new RegistroPago(nuevoId("ORD"), nuevoId("TX"),
                solicitud.claveIdempotencia, solicitud.medioPago, solicitud.monto,
                HuellaSolicitud.de(solicitud));
        RespuestaRegistro respuesta = repositorio.registrarPendiente(registro);
        if (respuesta.resultado == ResultadoRegistro.CONFLICTO) {
            traza("clave=" + solicitud.claveIdempotencia + " reutilizada con una solicitud distinta; se rechaza");
            throw new ClaveIdempotenciaEnConflicto(solicitud.claveIdempotencia);
        }
        if (respuesta.resultado == ResultadoRegistro.EXISTENTE) {
            traza("solicitud repetida clave=" + solicitud.claveIdempotencia
                    + "; se reutiliza " + respuesta.recibo.idOrden + " sin invocar la pasarela");
            return respuesta.recibo;
        }

        Despacho despacho = canal.despachar(new SolicitudCobro(registro.idTransaccion,
                registro.claveIdempotencia, registro.monto, solicitud.referenciaMedio));
        switch (despacho.tipo) {
            case ACEPTADO:
                traza(registro.idTransaccion + " despachada a " + solicitud.medioPago);
                return respuesta.recibo;
            case INCIERTO:
                traza(registro.idTransaccion + " sin acuse de " + solicitud.medioPago + " ("
                        + despacho.motivo + "); queda pendiente de conciliacion");
                return respuesta.recibo;
            default:
                resolver(new ResultadoCobro(registro.idTransaccion, registro.claveIdempotencia,
                        registro.medioPago, EstadoPago.RECHAZADA, registro.monto, "", despacho.motivo), "despacho");
                return new ReciboOrden(registro.idOrden, registro.idTransaccion, EstadoPago.RECHAZADA);
        }
    }

    private void resolver(ResultadoCobro resultado, String origen) {
        ResultadoAplicacion aplicacion = repositorio.aplicarResultado(resultado);
        String detalle = resultado.motivo.isEmpty() ? "" : " (" + resultado.motivo + ")";
        traza(resultado.idTransaccion + " " + resultado.estado + detalle + " por " + origen + " -> " + aplicacion);
        if (aplicacion == ResultadoAplicacion.CONFLICTIVO || aplicacion == ResultadoAplicacion.NOENCONTRADO) {
            bitacora.warning(CATEGORIA + ": resultado " + aplicacion + " para " + resultado.idTransaccion
                    + "; requiere revision de auditoria");
        }
    }

    /**
     * Cierra los pagos que siguen pendientes pasado el umbral de antiguedad:
     * recupera de la pasarela los resultados cuya notificacion se perdio y
     * expira los cobros que la pasarela nunca llego a registrar.
     */
    void conciliar() {
        try {
            Set<String> mediosSinServicio = new HashSet<>();
            for (RegistroPago pendiente : repositorio.listarPendientes(antiguedadConciliacionMs)) {
                if (!mediosSinServicio.contains(pendiente.medioPago) && !conciliar(pendiente)) {
                    mediosSinServicio.add(pendiente.medioPago);
                }
            }
        } catch (LocalException e) {
            traza("conciliacion aplazada: repositorio no disponible (" + e.ice_id() + ")");
        }
    }

    /** Devuelve falso si la pasarela no respondio a la consulta. */
    private boolean conciliar(RegistroPago pendiente) {
        CanalPasarela canal = pasarelasPorMedio.get(pendiente.medioPago);
        if (canal == null) {
            return true;
        }
        try {
            ResultadoCobro resultado = canal.consultar(pendiente.idTransaccion);
            if (resultado.estado != EstadoPago.PENDIENTE) {
                resolver(resultado, "conciliacion");
            }
            return true;
        } catch (CobroNoEncontrado e) {
            resolver(new ResultadoCobro(pendiente.idTransaccion, pendiente.claveIdempotencia,
                    pendiente.medioPago, EstadoPago.EXPIRADA, pendiente.monto, "",
                    "la pasarela no registro el cobro"), "conciliacion");
            return true;
        } catch (LocalException e) {
            traza("conciliacion de " + pendiente.idTransaccion + " aplazada: "
                    + pendiente.medioPago + " no disponible");
            return false;
        }
    }

    private void traza(String mensaje) {
        bitacora.trace(CATEGORIA, mensaje);
    }

    private static String nuevoId(String prefijo) {
        return prefijo + "-" + UUID.randomUUID().toString().substring(0, 13);
    }
}
