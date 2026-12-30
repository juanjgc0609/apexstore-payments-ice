package co.apexstore.nodo1.clientes;

import co.apexstore.contratos.ClaveIdempotenciaEnConflicto;
import co.apexstore.contratos.EstadoPago;
import co.apexstore.contratos.IGestionComprasPrx;
import co.apexstore.contratos.MedioPagoNoSoportado;
import co.apexstore.contratos.Monto;
import co.apexstore.contratos.OrdenNoEncontrada;
import co.apexstore.contratos.ReciboOrden;
import co.apexstore.contratos.SolicitudCompra;
import co.apexstore.contratos.SolicitudInvalida;

import java.util.UUID;

/**
 * Cliente de IGestionCompras. Representa por igual a WebApp y a MobileApp:
 * ambos consumen el mismo contrato y solo difieren en su nombre.
 */
final class ClienteCompras {

    private static final long INTERVALO_CONSULTA_MS = 250;

    private final String nombre;
    private final IGestionComprasPrx gestionCompras;

    ClienteCompras(String nombre, IGestionComprasPrx gestionCompras) {
        this.nombre = nombre;
        this.gestionCompras = gestionCompras;
    }

    String nombre() {
        return nombre;
    }

    static String nuevaClaveIdempotencia() {
        return "IDEM-" + UUID.randomUUID();
    }

    ReciboOrden comprar(String claveIdempotencia, String medioPago, long valorUnidadMenor, String moneda,
                        String referenciaMedio)
            throws SolicitudInvalida, MedioPagoNoSoportado, ClaveIdempotenciaEnConflicto {
        return gestionCompras.iniciarCompra(new SolicitudCompra(claveIdempotencia, medioPago,
                new Monto(valorUnidadMenor, moneda), referenciaMedio, new String[] {"SKU-1001"}));
    }

    EstadoPago esperarEstadoFinal(String idOrden, long plazoMs) throws OrdenNoEncontrada, InterruptedException {
        long limite = System.currentTimeMillis() + plazoMs;
        EstadoPago estado = gestionCompras.consultarEstadoOrden(idOrden);
        while (estado == EstadoPago.PENDIENTE && System.currentTimeMillis() < limite) {
            Thread.sleep(INTERVALO_CONSULTA_MS);
            estado = gestionCompras.consultarEstadoOrden(idOrden);
        }
        return estado;
    }
}
