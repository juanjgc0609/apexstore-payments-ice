package co.apexstore.nodo4.datos;

import com.zeroc.Ice.Communicator;
import com.zeroc.Ice.ObjectAdapter;
import com.zeroc.Ice.Util;

public final class ServidorDatos {

    private ServidorDatos() {
    }

    public static void main(String[] args) {
        String configuracion = args.length > 0 ? args[0] : "config/nodo4.cfg";
        try (Communicator comunicador = Util.initialize(args, configuracion)) {
            Runtime.getRuntime().addShutdownHook(new Thread(comunicador::shutdown));

            ObjectAdapter adaptador = comunicador.createObjectAdapter("Datos");
            adaptador.add(new RepositorioPagos(new BaseDatosPagos(), comunicador.getLogger()),
                    Util.stringToIdentity("RepositorioPagos"));
            adaptador.activate();

            comunicador.getLogger().trace("Nodo4", "Servidor de datos en servicio");
            comunicador.waitForShutdown();
        }
    }
}
