package co.apexstore.nodo2.ecommerce;

import co.apexstore.contratos.IPasarelaPagoPrx;
import co.apexstore.contratos.IProcesamientoPagosPrx;
import co.apexstore.contratos.IRepositorioPagosPrx;
import co.apexstore.contratos.IResolucionPagosPrx;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Properties;
import com.zeroc.Ice.Util;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class ServidorEcommerce {

    private static final String PREFIJO_PASARELA = "Pasarela.";
    private static final String PREFIJO_CREDENCIAL = "Credencial.";

    private ServidorEcommerce() {
    }

    public static void main(String[] args) {
        String configuracion = args.length > 0 ? args[0] : "config/nodo2.cfg";
        ScheduledExecutorService conciliador = Executors.newSingleThreadScheduledExecutor();
        try (Communicator comunicador = Util.initialize(args, configuracion)) {
            Runtime.getRuntime().addShutdownHook(new Thread(comunicador::shutdown));
            Properties propiedades = comunicador.getProperties();

            ProcesadorPagosContexto contexto = new ProcesadorPagosContexto(
                    pasarelasConfiguradas(comunicador),
                    IRepositorioPagosPrx.uncheckedCast(comunicador.propertyToProxy("Repositorio.Proxy")),
                    propiedades.getPropertyAsIntWithDefault("Conciliacion.AntiguedadMs", 3000),
                    comunicador.getLogger());

            ObjectAdapter interno = comunicador.createObjectAdapter("");
            IProcesamientoPagosPrx procesamiento = IProcesamientoPagosPrx.uncheckedCast(
                    interno.add(contexto.puertoProcesamiento(), Util.stringToIdentity("ProcesamientoPagos")));
            IResolucionPagosPrx resolucion = IResolucionPagosPrx.uncheckedCast(
                    interno.add(contexto.puertoResolucion(), Util.stringToIdentity("ResolucionPagos")));
            interno.activate();

            ObjectAdapter publico = comunicador.createObjectAdapter("Publico");
            publico.add(new ServicioCheckout(procesamiento), Util.stringToIdentity("GestionCompras"));
            publico.activate();

            ObjectAdapter notificaciones = comunicador.createObjectAdapter("Notificaciones");
            notificaciones.add(new ReceptorNotificacionesPago(credenciales(propiedades), resolucion),
                    Util.stringToIdentity("ReceptorNotificaciones"));
            notificaciones.activate();

            long intervaloMs = propiedades.getPropertyAsIntWithDefault("Conciliacion.IntervaloMs", 1000);
            conciliador.scheduleWithFixedDelay(contexto::conciliar, intervaloMs, intervaloMs, TimeUnit.MILLISECONDS);

            comunicador.getLogger().trace("Nodo2", "Servidor e-commerce en servicio");
            comunicador.waitForShutdown();
        } finally {
            conciliador.shutdownNow();
        }
    }

    private static Map<String, CanalPasarela> pasarelasConfiguradas(Communicator comunicador) {
        Properties propiedades = comunicador.getProperties();
        int timeoutMs = propiedades.getPropertyAsIntWithDefault("Despacho.TimeoutMs", 500);
        int cupos = propiedades.getPropertyAsIntWithDefault("Aislamiento.CuposPorPasarela", 32);
        int umbralFallos = propiedades.getPropertyAsIntWithDefault("Circuito.UmbralFallos", 3);
        long esperaMs = propiedades.getPropertyAsIntWithDefault("Circuito.EsperaMs", 4000);

        Map<String, String> configuradas = propiedades.getPropertiesForPrefix(PREFIJO_PASARELA);
        int hilosMaximos = propiedades.getPropertyAsIntWithDefault("Ice.ThreadPool.Server.SizeMax",
                propiedades.getPropertyAsIntWithDefault("Ice.ThreadPool.Server.Size", 1));
        if (cupos * configuradas.size() >= hilosMaximos) {
            throw new IllegalStateException("Aislamiento.CuposPorPasarela (" + cupos + ") por "
                    + configuradas.size() + " pasarelas debe ser menor que Ice.ThreadPool.Server.SizeMax ("
                    + hilosMaximos + ") para que ninguna combinacion de pasarelas agote el pool de despacho");
        }

        Map<String, CanalPasarela> pasarelas = new HashMap<>();
        configuradas.forEach((propiedad, proxy) -> {
            String medioPago = propiedad.substring(PREFIJO_PASARELA.length());
            pasarelas.put(medioPago, new CanalPasarela(
                    IPasarelaPagoPrx.uncheckedCast(comunicador.stringToProxy(proxy)),
                    timeoutMs, new GuardiaPasarela(cupos, umbralFallos, esperaMs)));
        });
        return pasarelas;
    }

    private static Map<String, String> credenciales(Properties propiedades) {
        Map<String, String> credenciales = new HashMap<>();
        propiedades.getPropertiesForPrefix(PREFIJO_CREDENCIAL).forEach((propiedad, credencial) ->
                credenciales.put(propiedad.substring(PREFIJO_CREDENCIAL.length()), credencial));
        return credenciales;
    }
}
