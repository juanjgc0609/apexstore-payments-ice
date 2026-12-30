# ApexStore: procesamiento distribuido de pagos con ZeroC ICE

Autor: Juan José Gordillo Córdoba. El análisis de los principios de diseño y el diagrama de despliegue y componentes están en `docs/design-report.pdf`.

Implementación en Java, sobre el middleware ICE 3.7, del diagrama de despliegue y componentes del informe. Cada nodo del diagrama es un proceso independiente con su propio archivo de configuración, y toda comunicación entre componentes pasa por los contratos Slice de `contratos/src/main/slice/ApexStore.ice`. Las tres pasarelas son simuladas y no se conectan a ningún servicio financiero.

## Requisitos

JDK 11 o superior, ZeroC Ice 3.7.10 con `slice2java` en el PATH y conexión a Maven Central para descargar `com.zeroc:ice:3.7.10`. El proyecto incluye el wrapper de Gradle.

## Ejecución

En Linux o macOS, un solo comando compila, levanta los nodos 4, 3 y 2 y ejecuta los escenarios del nodo 1:

    ./scripts/ejecutar-demo.sh

Para ejecutar cada nodo en su propia terminal (cualquier sistema operativo), desde la raíz del proyecto y en este orden:

    ./gradlew :nodo4-datos:run
    ./gradlew :nodo3-pasarelas:run
    ./gradlew :nodo2-ecommerce:run
    ./gradlew :nodo1-clientes:run

Para desplegar en cuatro máquinas basta con cambiar las direcciones `-h localhost` de los archivos `config/nodoN.cfg`.

## Correspondencia entre el diagrama y el código

| Nodo | Componente del diagrama | Clase | Interfaz provista | Interfaces requeridas |
|---|---|---|---|---|
| 1 | WebApp, MobileApp | `ClienteCompras` | | `IGestionCompras` |
| 2 | ServicioCheckout | `ServicioCheckout` | `IGestionCompras` | `IProcesamientoPagos` |
| 2 | ProcesadorPagosContexto | `ProcesadorPagosContexto` | `IProcesamientoPagos`, `IResolucionPagos` | `IPasarelaPago`, `IRepositorioPagos` |
| 2 | ReceptorNotificacionesPago | `ReceptorNotificacionesPago` | `INotificacionPago` | `IResolucionPagos` |
| 3 | EstrategiaStripe, EstrategiaPSE, EstrategiaCripto | clases homónimas, sobre `EstrategiaSimulada` | `IPasarelaPago` | `INotificacionPago` |
| 4 | RepositorioPagos | `RepositorioPagos` | `IRepositorioPagos` | |
| 4 | BaseDatosPagos | `BaseDatosPagos` | | |

Rutas de comunicación: nodo 1 a nodo 2 por el puerto 10000; nodo 2 a nodo 3 por el 10002 y de vuelta por el 10001; nodo 2 a nodo 4 por el 10003. El nodo 3 no tiene en su configuración ninguna dirección del nodo 4 y su código no referencia el repositorio.

## Decisiones de diseño detallado

**Strategy.** El contexto requiere una sola interfaz, `IPasarelaPago`. La estrategia concreta se resuelve en ejecución con el valor de `medioPago`, a partir de las entradas `Pasarela.<MEDIO>` de `config/nodo2.cfg`. El medio de pago es una cadena abierta, de modo que agregar una pasarela consiste en desplegar en el nodo 3 un componente que provea `IPasarelaPago` y añadir su entrada de configuración y su credencial en el nodo 2, sin modificar código de ese nodo.

**Referencia opaca.** `referenciaMedio` solo la interpreta la estrategia seleccionada: un token de tarjeta, una autorización bancaria o una dirección de billetera. El contrato no transporta CVC ni campos propios de un medio.

**Origen del callback.** El receptor exige la credencial de la pasarela y que esa pasarela sea la emisora declarada en el resultado; el repositorio además contrasta medio, clave y monto con lo registrado.

**Dueño único del estado.** Solo `ProcesadorPagosContexto` invoca `aplicarResultado`, sea por notificación, por rechazo en el despacho o por conciliación. El receptor valida origen y forma del callback y lo entrega por `IResolucionPagos`; esa interfaz y `IProcesamientoPagos` se publican en un adaptador sin endpoints, alcanzable únicamente por invocaciones colocadas dentro del nodo 2.

**Idempotencia.** La clave nace en el cliente. `registrarPendiente` garantiza su unicidad dentro de una unidad de trabajo y compara una huella SHA-256 de la solicitud (medio, monto, moneda, referencia y artículos). Con la misma clave y la misma huella el contexto devuelve el recibo existente y no invoca la pasarela; con la misma clave y otra huella responde CONFLICTO y el cliente recibe `ClaveIdempotenciaEnConflicto`. `aplicarResultado` distingue APLICADO, DUPLICADO, CONFLICTIVO y NOENCONTRADO, y actualiza transacción y orden en la misma unidad de trabajo.

**Tolerancia a fallos.** Cada pasarela tiene su propio `CanalPasarela` con timeout de invocación, cupo de invocaciones simultáneas y cortacircuitos. El aislamiento es lógico: las tres estrategias comparten el proceso del nodo 3 y los despachos comparten el pool de hilos del nodo 2. Por eso el arranque exige que la suma de cupos (12 por pasarela) sea menor que `Ice.ThreadPool.Server.SizeMax` (64), de modo que ninguna combinación de pasarelas lentas pueda ocupar todos los hilos. La conciliación consulta la pasarela sin pasar por el cortacircuitos, porque debe poder recuperar resultados aunque el despacho esté cortado; queda acotada por el timeout y, si una pasarela no responde, omite sus demás pendientes en esa pasada. Un timeout deja la transacción PENDIENTE, porque no se sabe si la pasarela recibió el cobro; el conciliador consulta `consultarCobro` y la cierra con el resultado real o como EXPIRADA si la pasarela no la registró. `Conciliacion.AntiguedadMs` debe ser mayor que el tiempo máximo en que una pasarela puede registrar un cobro tardío.

## Escenarios verificados

`EscenariosDemo` ejecuta 18 escenarios y termina con código distinto de cero si alguno falla: aprobación por los tres medios, rechazo del emisor, cancelación bancaria, ventana de pago vencida, referencia ajena al medio, callback duplicado, callback perdido recuperado por conciliación, reintento con la misma clave, misma clave con otro monto, medio no configurado, solicitud inválida y caída de PSE (ráfaga de 20 solicitudes contenida por el cupo de 12, apertura del circuito, tarjeta no afectada, cierre de órdenes sin acuse y recuperación). Demuestran corrección funcional y tolerancia a los fallos simulados, no capacidad ni disponibilidad.

Los sufijos `#caida`, `#duplicado` y `#sincallback` en la referencia inyectan fallos en cualquier pasarela simulada.

## Diferencias declaradas respecto al diseño

1. El enlace del nodo 1 al nodo 2 usa ICE sobre TCP en lugar de HTTPS, porque toda la comunicación del sistema se hace con ICE. Ningún canal va cifrado; en producción correspondería IceSSL.
2. La base de datos es un almacén en memoria. Simula la atomicidad y la serialización de las operaciones críticas dentro de un proceso; no ofrece durabilidad, recuperación ni reversión, y no pretende demostrar las propiedades ACID de un motor relacional.
3. El origen del callback se autentica con una credencial por pasarela en el contexto de la invocación ICE. Viaja sin cifrar y no equivale a TLS mutuo; en producción se requeriría un canal autenticado y cifrado, por ejemplo IceSSL.
4. Refinamientos de los contratos respecto al diagrama del informe: `registrarPendiente` retorna el recibo junto con el resultado y admite CONFLICTO; `listarPendientes` da soporte a la conciliación; `RegistroPago` lleva `huellaSolicitud`; `ResultadoCobro` lleva `medioPago`; `iniciarCompra` e `iniciarPago` pueden lanzar `ClaveIdempotenciaEnConflicto`.
5. El cliente conoce el estado final por consulta periódica, no por notificación.
6. No hay redundancia de nodos ni medición de latencia, de modo que el código no demuestra RAS-01 ni RAS-02.
7. El módulo `contratos` es compartido por todos los nodos; la ausencia de dependencia del nodo 3 hacia el repositorio se cumple en código y configuración, pero no la impone el compilador.
8. Si una pasarela registrara un cobro después de que la conciliación lo expiró, el resultado tardío quedaría como CONFLICTIVO en auditoría y exigiría un reverso manual. El contrato no incluye una operación de anulación en la pasarela.

## Roles del patrón Strategy

`IPasarelaPago` es la estrategia, `EstrategiaStripe`, `EstrategiaPSE` y `EstrategiaCripto` son las estrategias concretas y `ProcesadorPagosContexto` es el contexto. `EstrategiaSimulada` no forma parte del patrón: es una clase base que reúne el comportamiento común de la simulación.

## Evidencia de las decisiones de diseño

| Corrección | Contrato o clase | Escenario |
|---|---|---|
| Contrato único de pasarela | `IPasarelaPago`, `CanalPasarela` | 01 a 03, 07 |
| Cripto sin acceso a la base | `EstrategiaCripto`, `config/nodo3.cfg` | 03, 06, 09 |
| Notificación de rechazo y expiración | `INotificacionPago.notificarResultado` | 04 a 06 |
| Contexto como dueño único del estado | `ProcesadorPagosContexto.resolver` | 08, 09, 17 |
| Persistencia sin tecnología en el contrato | `IRepositorioPagos`, `RepositorioPagos` | todos |
| Idempotencia | `registrarPendiente`, `aplicarResultado`, `HuellaSolicitud` | 08, 10, 11 |
| Aislamiento de fallos por pasarela | `GuardiaPasarela` | 14 a 18 |
| Extensión por configuración | `ServidorEcommerce.pasarelasConfiguradas` | 12 |
