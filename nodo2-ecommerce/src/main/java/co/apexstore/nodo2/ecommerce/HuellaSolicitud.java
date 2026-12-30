package co.apexstore.nodo2.ecommerce;

import co.apexstore.contratos.SolicitudCompra;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Resumen de los datos de una solicitud de compra que determinan el cobro.
 * Permite distinguir un reintento legitimo de la reutilizacion de una clave
 * de idempotencia con una solicitud distinta, sin persistir la referencia
 * del medio de pago en claro.
 */
final class HuellaSolicitud {

    private static final char SEPARADOR = '\u001f';

    private HuellaSolicitud() {
    }

    static String de(SolicitudCompra solicitud) {
        StringBuilder datos = new StringBuilder()
                .append(solicitud.medioPago).append(SEPARADOR)
                .append(solicitud.monto.valorUnidadMenor).append(SEPARADOR)
                .append(solicitud.monto.moneda).append(SEPARADOR)
                .append(solicitud.referenciaMedio);
        for (String item : solicitud.items) {
            datos.append(SEPARADOR).append(item);
        }
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256")
                    .digest(datos.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hexadecimal = new StringBuilder(resumen.length * 2);
            for (byte b : resumen) {
                hexadecimal.append(String.format("%02x", b));
            }
            return hexadecimal.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible en la plataforma", e);
        }
    }
}
