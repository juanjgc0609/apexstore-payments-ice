package co.apexstore.nodo1.clientes;

import co.apexstore.contratos.ClaveIdempotenciaEnConflicto;
import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.IGestionComprasPrx;
import co.apexstore.contratos.MedioPagoNoSoportado;
import co.apexstore.contratos.ReciboOrden;
import co.apexstore.contratos.SolicitudInvalida;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Recorre los flujos del diseno contra los nodos desplegados y verifica el
 * estado final de cada orden. Termina con codigo distinto de cero si algun
 * escenario no produce el resultado esperado.
 */
public final class EscenariosDemo {

    private static final long PLAZO_MS = 12000;
    private static final long ESPERA_RECUPERACION_CIRCUITO_MS = 4500;
    private static final int CUPOS_POR_PASARELA = 12;
    private static final int RAFAGA_PSE = 20;

    private final ClienteCompras web;
    private final ClienteCompras movil;
    private int fallidos;

    private EscenariosDemo(IGestionComprasPrx gestionCompras) {
        this.web = new ClienteCompras("WebApp", gestionCompras);
        this.movil = new ClienteCompras("MobileApp", gestionCompras);
    }

    public static void main(String[] args) throws Exception {
        String configuracion = args.length > 0 ? args[0] : "config/nodo1.cfg";
        int fallidos;
        try (Communicator comunicador = Util.initialize(args, configuracion)) {
            IGestionComprasPrx gestionCompras = IGestionComprasPrx.checkedCast(
                    comunicador.propertyToProxy("GestionCompras.Proxy"));
            EscenariosDemo demo = new EscenariosDemo(gestionCompras);
            demo.ejecutar();
            fallidos = demo.fallidos;
        }
        System.out.println();
        System.out.println(fallidos == 0
                ? "Todos los escenarios produjeron el resultado esperado."
                : fallidos + " escenario(s) no produjeron el resultado esperado.");
        System.exit(fallidos == 0 ? 0 : 1);
    }

    private void ejecutar() throws Exception {
        pago("01 Tarjeta aprobada", web, "STRIPE", 4999, "USD", "tok_visa", EstadoPago.APROBADA);
        pago("02 Debito bancario aprobado", movil, "PSE", 18500000, "COP", "pse_bancolombia_778", EstadoPago.APROBADA);
        pago("03 Criptomoneda aprobada", web, "CRIPTO", 125000, "BTC", "bc1qxy2kgdygjrsqtzq2n0yrf", EstadoPago.APROBADA);
        pago("04 Tarjeta sin fondos", movil, "STRIPE", 4999, "USD", "tok_sinfondos", EstadoPago.RECHAZADA);
        pago("05 Debito cancelado en el banco", web, "PSE", 9900000, "COP", "pse_cancelado", EstadoPago.RECHAZADA);
        pago("06 Ventana cripto vencida", movil, "CRIPTO", 125000, "BTC", "bc1sinpago", EstadoPago.EXPIRADA);
        pago("07 Referencia ajena al medio", web, "STRIPE", 4999, "USD", "pse_bancolombia_778", EstadoPago.RECHAZADA);
        pago("08 Callback duplicado", movil, "STRIPE", 4999, "USD", "tok_visa#duplicado", EstadoPago.APROBADA);
        pago("09 Callback perdido, conciliacion", web, "CRIPTO", 125000, "BTC", "bc1qxy2kgdygjrsq#sincallback",
                EstadoPago.APROBADA);
        reintentoIdempotente();
        claveReutilizadaConOtraSolicitud();
        medioNoSoportado();
        solicitudInvalida();
        aislamientoDeFallos();
    }

    private void pago(String escenario, ClienteCompras cliente, String medioPago, long valor, String moneda,
                      String referencia, EstadoPago esperado) throws Exception {
        ReciboOrden recibo = cliente.comprar(ClienteCompras.nuevaClaveIdempotencia(), medioPago, valor, moneda,
                referencia);
        EstadoPago estado = cliente.esperarEstadoFinal(recibo.idOrden, PLAZO_MS);
        registrar(escenario, cliente.nombre() + " " + recibo.idOrden + " -> " + estado, estado == esperado);
    }

    private void reintentoIdempotente() throws Exception {
        String clave = ClienteCompras.nuevaClaveIdempotencia();
        ReciboOrden primero = web.comprar(clave, "STRIPE", 4999, "USD", "tok_visa");
        ReciboOrden reintento = web.comprar(clave, "STRIPE", 4999, "USD", "tok_visa");
        EstadoPago estado = web.esperarEstadoFinal(primero.idOrden, PLAZO_MS);
        boolean mismaOperacion = primero.idOrden.equals(reintento.idOrden)
                && primero.idTransaccion.equals(reintento.idTransaccion);
        registrar("10 Reintento con la misma clave",
                "una sola orden " + primero.idOrden + " -> " + estado,
                mismaOperacion && estado == EstadoPago.APROBADA);
    }

    private void medioNoSoportado() throws Exception {
        boolean rechazado = false;
        try {
            movil.comprar(ClienteCompras.nuevaClaveIdempotencia(), "BILLETERA", 1000, "COP", "wal_1");
        } catch (MedioPagoNoSoportado e) {
            rechazado = true;
        }
        registrar("12 Medio de pago no configurado", "MedioPagoNoSoportado", rechazado);
    }

    private void solicitudInvalida() throws Exception {
        String motivo = null;
        try {
            web.comprar(ClienteCompras.nuevaClaveIdempotencia(), "STRIPE", 0, "USD", "tok_visa");
        } catch (SolicitudInvalida e) {
            motivo = e.motivo;
        }
        registrar("13 Monto no positivo", "SolicitudInvalida: " + motivo, motivo != null);
    }

    private void claveReutilizadaConOtraSolicitud() throws Exception {
        String clave = ClienteCompras.nuevaClaveIdempotencia();
        ReciboOrden original = movil.comprar(clave, "STRIPE", 4999, "USD", "tok_visa");
        boolean rechazada = false;
        try {
            movil.comprar(clave, "STRIPE", 499900, "USD", "tok_visa");
        } catch (ClaveIdempotenciaEnConflicto e) {
            rechazada = true;
        }
        EstadoPago estado = movil.esperarEstadoFinal(original.idOrden, PLAZO_MS);
        registrar("11 Misma clave, otro monto", "ClaveIdempotenciaEnConflicto; original -> " + estado,
                rechazada && estado == EstadoPago.APROBADA);
    }

    private void aislamientoDeFallos() throws Exception {
        ExecutorService rafaga = Executors.newFixedThreadPool(RAFAGA_PSE);
        List<Future<ReciboOrden>> envios = new ArrayList<>();
        for (int i = 0; i < RAFAGA_PSE; i++) {
            envios.add(rafaga.submit(() -> movil.comprar(ClienteCompras.nuevaClaveIdempotencia(), "PSE",
                    5000000, "COP", "pse_bancolombia_778#caida")));
        }
        List<ReciboOrden> sinAcuse = new ArrayList<>();
        int contenidas = 0;
        for (Future<ReciboOrden> envio : envios) {
            ReciboOrden recibo = envio.get();
            if (recibo.estado == EstadoPago.RECHAZADA) {
                contenidas++;
            } else {
                sinAcuse.add(recibo);
            }
        }
        rafaga.shutdown();
        registrar("14 PSE caida: cupo de la pasarela",
                RAFAGA_PSE + " simultaneas: " + sinAcuse.size() + " despachadas, " + contenidas + " contenidas",
                sinAcuse.size() == CUPOS_POR_PASARELA && contenidas == RAFAGA_PSE - CUPOS_POR_PASARELA);

        long inicio = System.nanoTime();
        ReciboOrden cortado = movil.comprar(ClienteCompras.nuevaClaveIdempotencia(), "PSE", 5000000, "COP",
                "pse_bancolombia_778");
        long respuestaMs = (System.nanoTime() - inicio) / 1_000_000;
        registrar("15 PSE caida: circuito abierto",
                "respuesta en " + respuestaMs + " ms -> " + cortado.estado,
                cortado.estado == EstadoPago.RECHAZADA);

        pago("16 PSE caida: tarjeta no se afecta", web, "STRIPE", 4999, "USD", "tok_visa", EstadoPago.APROBADA);

        boolean expiradas = true;
        for (ReciboOrden recibo : sinAcuse) {
            expiradas &= movil.esperarEstadoFinal(recibo.idOrden, PLAZO_MS) == EstadoPago.EXPIRADA;
        }
        registrar("17 PSE caida: ordenes sin acuse",
                sinAcuse.size() + " ordenes cerradas como EXPIRADA por conciliacion", expiradas);

        Thread.sleep(ESPERA_RECUPERACION_CIRCUITO_MS);
        pago("18 PSE recuperada", movil, "PSE", 5000000, "COP", "pse_bancolombia_778", EstadoPago.APROBADA);
    }

    private void registrar(String escenario, String detalle, boolean correcto) {
        if (!correcto) {
            fallidos++;
        }
        System.out.printf("%-8s %-36s %s%n", correcto ? "[OK]" : "[FALLO]", escenario, detalle);
    }
}
