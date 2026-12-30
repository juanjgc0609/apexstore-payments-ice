#pragma once

[["java:package:co.apexstore"]]
module contratos
{
    enum EstadoPago { PENDIENTE, APROBADA, RECHAZADA, EXPIRADA };
    enum ResultadoRegistro { CREADA, EXISTENTE, CONFLICTO };
    enum ResultadoAplicacion { APLICADO, DUPLICADO, CONFLICTIVO, NOENCONTRADO };

    struct Monto
    {
        long valorUnidadMenor;
        string moneda;
    };

    sequence<string> Items;

    struct SolicitudCompra
    {
        string claveIdempotencia;
        string medioPago;
        Monto monto;
        string referenciaMedio;
        Items items;
    };

    struct ReciboOrden
    {
        string idOrden;
        string idTransaccion;
        EstadoPago estado;
    };

    struct SolicitudCobro
    {
        string idTransaccion;
        string claveIdempotencia;
        Monto monto;
        string referenciaMedio;
    };

    struct AcuseCobro
    {
        string idTransaccion;
        bool aceptado;
        string motivo;
    };

    struct ResultadoCobro
    {
        string idTransaccion;
        string claveIdempotencia;
        string medioPago;
        EstadoPago estado;
        Monto monto;
        string referenciaExterna;
        string motivo;
    };

    struct RegistroPago
    {
        string idOrden;
        string idTransaccion;
        string claveIdempotencia;
        string medioPago;
        Monto monto;
        string huellaSolicitud;
    };

    sequence<RegistroPago> RegistrosPago;

    struct RespuestaRegistro
    {
        ResultadoRegistro resultado;
        ReciboOrden recibo;
    };

    exception SolicitudInvalida { string motivo; };
    exception MedioPagoNoSoportado { string medioPago; };
    exception ClaveIdempotenciaEnConflicto { string claveIdempotencia; };
    exception OrdenNoEncontrada { string idOrden; };
    exception CobroNoEncontrado { string idTransaccion; };
    exception NotificacionRechazada { string motivo; };

    interface IGestionCompras
    {
        ReciboOrden iniciarCompra(SolicitudCompra solicitud)
            throws SolicitudInvalida, MedioPagoNoSoportado, ClaveIdempotenciaEnConflicto;
        idempotent EstadoPago consultarEstadoOrden(string idOrden)
            throws OrdenNoEncontrada;
    };

    interface IProcesamientoPagos
    {
        ReciboOrden iniciarPago(SolicitudCompra solicitud)
            throws MedioPagoNoSoportado, ClaveIdempotenciaEnConflicto;
        idempotent EstadoPago consultarEstado(string idOrden)
            throws OrdenNoEncontrada;
    };

    interface IResolucionPagos
    {
        void resolverPago(ResultadoCobro resultado);
    };

    interface IPasarelaPago
    {
        AcuseCobro iniciarCobro(SolicitudCobro solicitud);
        idempotent ResultadoCobro consultarCobro(string idTransaccion)
            throws CobroNoEncontrado;
    };

    interface INotificacionPago
    {
        void notificarResultado(ResultadoCobro resultado)
            throws NotificacionRechazada;
    };

    interface IRepositorioPagos
    {
        RespuestaRegistro registrarPendiente(RegistroPago registro);
        ResultadoAplicacion aplicarResultado(ResultadoCobro resultado);
        idempotent EstadoPago consultarEstado(string idOrden)
            throws OrdenNoEncontrada;
        idempotent RegistrosPago listarPendientes(long antiguedadMinimaMs);
    };
};
