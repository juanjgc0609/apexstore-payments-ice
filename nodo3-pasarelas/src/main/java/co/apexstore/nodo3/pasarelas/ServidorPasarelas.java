package co.apexstore.nodo3.pasarelas;

import co.apexstore.contratos.INotificacionPagoPrx;
import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.Logger;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Properties;
import com.zeroc.Ice.Util;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

public final class ServidorPasarelas {

    private ServidorPasarelas() {
    }

    public static void main(String[] args) {
        String configuracion = args.length > 0 ? args[0] : "config/nodo3.cfg";
        ScheduledExecutorService planificador = Executors.newScheduledThreadPool(8);
        try (Communicator comunicador = Util.initialize(args, configuracion)) {
            Runtime.getRuntime().addShutdownHook(new Thread(comunicador::shutdown));

            Properties propiedades = comunicador.getProperties();
            Logger bitacora = comunicador.getLogger();
            INotificacionPagoPrx receptor = INotificacionPagoPrx.uncheckedCast(
                    comunicador.propertyToProxy("Receptor.Proxy"));
            long caidaMs = propiedades.getPropertyAsIntWithDefault("Simulacion.CaidaMs", 2000);

            ObjectAdapter adaptador = comunicador.createObjectAdapter("Pasarelas");
            adaptador.add(new EstrategiaStripe(propiedades.getProperty("Credencial.STRIPE"), receptor, planificador,
                            propiedades.getPropertyAsIntWithDefault("Simulacion.Stripe.LatenciaMs", 300),
                            caidaMs, bitacora),
                    Util.stringToIdentity("PasarelaStripe"));
            adaptador.add(new EstrategiaPSE(propiedades.getProperty("Credencial.PSE"), receptor, planificador,
                            propiedades.getPropertyAsIntWithDefault("Simulacion.PSE.LatenciaMs", 800),
                            caidaMs, bitacora),
                    Util.stringToIdentity("PasarelaPSE"));
            adaptador.add(new EstrategiaCripto(propiedades.getProperty("Credencial.CRIPTO"), receptor, planificador,
                            propiedades.getPropertyAsIntWithDefault("Simulacion.Cripto.LatenciaMs", 1500),
                            caidaMs, bitacora),
                    Util.stringToIdentity("PasarelaCripto"));
            adaptador.activate();

            bitacora.trace("Nodo3", "Servidor de pasarelas simuladas en servicio");
            comunicador.waitForShutdown();
        } finally {
            planificador.shutdownNow();
        }
    }
}
