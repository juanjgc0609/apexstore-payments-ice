package co.apexstore.nodo4.datos;

import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.IRepositorioPagos;
import co.apexstore.contratos.OrdenNoEncontrada;
import co.apexstore.contratos.ReciboOrden;
import co.apexstore.contratos.RegistroPago;
import co.apexstore.contratos.RespuestaRegistro;
import co.apexstore.contratos.ResultadoAplicacion;
import co.apexstore.contratos.ResultadoCobro;
import co.apexstore.contratos.ResultadoRegistro;
import co.apexstore.nodo4.datos.BaseDatosPagos.FilaTransaccion;
import com.zeroc.Ice.Current;
import com.zeroc.Ice.Logger;

import java.util.ArrayList;
import java.util.List;

final class RepositorioPagos implements IRepositorioPagos {

    private static final String CATEGORIA = "RepositorioPagos";

    private final BaseDatosPagos baseDatos;
    private final Logger bitacora;

    RepositorioPagos(BaseDatosPagos baseDatos, Logger bitacora) {
        this.baseDatos = baseDatos;
        this.bitacora = bitacora;
    }

    @Override
    public RespuestaRegistro registrarPendiente(RegistroPago registro, Current current) {
        RespuestaRegistro respuesta = baseDatos.enTransaccion(tablas -> {
            String idExistente = tablas.transaccionPorClave.get(registro.claveIdempotencia);
            if (idExistente != null) {
                FilaTransaccion fila = tablas.transacciones.get(idExistente);
                if (!fila.registro.huellaSolicitud.equals(registro.huellaSolicitud)) {
                    tablas.auditoria.add(registro.claveIdempotencia
                            + ": clave de idempotencia reutilizada con una solicitud distinta");
                    return new RespuestaRegistro(ResultadoRegistro.CONFLICTO,
                            new ReciboOrden("", "", EstadoPago.PENDIENTE));
                }
                return new RespuestaRegistro(ResultadoRegistro.EXISTENTE,
                        new ReciboOrden(fila.registro.idOrden, fila.registro.idTransaccion, fila.estado));
            }
            tablas.transaccionPorClave.put(registro.claveIdempotencia, registro.idTransaccion);
            tablas.transacciones.put(registro.idTransaccion,
                    new FilaTransaccion(registro, System.currentTimeMillis()));
            tablas.ordenes.put(registro.idOrden, EstadoPago.PENDIENTE);
            return new RespuestaRegistro(ResultadoRegistro.CREADA,
                    new ReciboOrden(registro.idOrden, registro.idTransaccion, EstadoPago.PENDIENTE));
        });
        bitacora.trace(CATEGORIA, "registrarPendiente clave=" + registro.claveIdempotencia
                + " -> " + respuesta.resultado + " orden=" + respuesta.recibo.idOrden);
        return respuesta;
    }

    @Override
    public ResultadoAplicacion aplicarResultado(ResultadoCobro resultado, Current current) {
        ResultadoAplicacion aplicacion = baseDatos.enTransaccion(tablas -> {
            FilaTransaccion fila = tablas.transacciones.get(resultado.idTransaccion);
            if (fila == null) {
                return ResultadoAplicacion.NOENCONTRADO;
            }
            String inconsistencia = inconsistencia(fila, resultado);
            if (inconsistencia != null) {
                tablas.auditoria.add(resultado.idTransaccion + ": " + inconsistencia);
                return ResultadoAplicacion.CONFLICTIVO;
            }
            if (fila.estado == resultado.estado) {
                return ResultadoAplicacion.DUPLICADO;
            }
            fila.estado = resultado.estado;
            fila.referenciaExterna = resultado.referenciaExterna;
            fila.motivo = resultado.motivo;
            tablas.ordenes.put(fila.registro.idOrden, resultado.estado);
            return ResultadoAplicacion.APLICADO;
        });
        bitacora.trace(CATEGORIA, "aplicarResultado tx=" + resultado.idTransaccion
                + " estado=" + resultado.estado + " -> " + aplicacion);
        return aplicacion;
    }

    @Override
    public EstadoPago consultarEstado(String idOrden, Current current) throws OrdenNoEncontrada {
        EstadoPago estado = baseDatos.enTransaccion(tablas -> tablas.ordenes.get(idOrden));
        if (estado == null) {
            throw new OrdenNoEncontrada(idOrden);
        }
        return estado;
    }

    @Override
    public RegistroPago[] listarPendientes(long antiguedadMinimaMs, Current current) {
        long limite = System.currentTimeMillis() - antiguedadMinimaMs;
        List<RegistroPago> pendientes = baseDatos.enTransaccion(tablas -> {
            List<RegistroPago> seleccion = new ArrayList<>();
            for (FilaTransaccion fila : tablas.transacciones.values()) {
                if (fila.estado == EstadoPago.PENDIENTE && fila.registradaEpochMs <= limite) {
                    seleccion.add(fila.registro);
                }
            }
            return seleccion;
        });
        return pendientes.toArray(new RegistroPago[0]);
    }

    private static String inconsistencia(FilaTransaccion fila, ResultadoCobro resultado) {
        if (resultado.estado == EstadoPago.PENDIENTE) {
            return "el resultado no es un estado final";
        }
        if (!fila.registro.claveIdempotencia.equals(resultado.claveIdempotencia)) {
            return "la clave de idempotencia no coincide con la registrada";
        }
        if (!fila.registro.medioPago.equals(resultado.medioPago)) {
            return "el medio de pago emisor no coincide con el registrado";
        }
        if (fila.registro.monto.valorUnidadMenor != resultado.monto.valorUnidadMenor
                || !fila.registro.monto.moneda.equals(resultado.monto.moneda)) {
            return "el monto no coincide con el registrado";
        }
        if (fila.estado != EstadoPago.PENDIENTE && fila.estado != resultado.estado) {
            return "estado final " + fila.estado + " frente a resultado " + resultado.estado;
        }
        return null;
    }
}
