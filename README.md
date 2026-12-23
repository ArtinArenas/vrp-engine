# VRP Engine

Motor de ruteo puro para resolver el problema de ruteo de vehículos (VRP). Trabaja solo con
coordenadas: recibe depósitos, entregas y vehículos ya geocodificados, pide la matriz de
tiempos y distancias a los servicios de ruteo disponibles (Valhalla y/o OSRM) y devuelve las
rutas optimizadas con OR-Tools.

El motor no guarda estado ni conoce usuarios, pedidos o choferes: eso es responsabilidad de la
API que lo usa (por ejemplo, el backend de `Solucion_VRP`).

## Funcionalidades

- **Lectura de problemas** desde JSON, CSV, Excel (`.xlsx`) y XML, con validación y errores por fila.
- **Planificación** con:
  - capacidad heterogénea por vehículo, en hasta tres medidas a la vez: unidades
    (`capacidad` / `demanda`), peso (`pesoMaxKg` / `pesoKg`) y volumen (`volumenMaxM3` /
    `volumenM3`). Peso y volumen son opcionales: un vehículo sin límite no los controla y una
    entrega sin datos pesa 0. Una entrega que no entra en ningún vehículo se omite con motivo
    `CAPACIDAD_INDIVIDUAL`, indicando qué medida se pasa;
  - ventanas horarias por entrega y jornada por vehículo (`horaSalida` / `horaFin`);
  - depósitos de salida y llegada distintos por vehículo;
  - horario de los depósitos: la salida espera a que abra el depósito y el regreso (y cada
    recarga entre viajes) debe ser antes del cierre. Un cierre de 23:59 o posterior se toma
    como "sin cierre";
  - varios viajes por vehículo (`maxViajes`): cada viaje sale recién cuando volvió el anterior
    y pasó la estadía en el depósito;
  - compatibilidad vehículo / entrega (opcional): cada entrega puede pedir `requisitos`
    (ej. `CONGELADO`) y solo va en un vehículo cuyas `habilitaciones` los incluyan a todos.
    Sin requisitos, una entrega va en cualquier vehículo, como antes. Si ningún vehículo sirve,
    se omite con motivo `SIN_VEHICULO_COMPATIBLE`;
  - clases de carga incompatibles (opcional): cada entrega puede tener `clases` (ej. `ALIMENTO`,
    `LACTEOS`) y el problema una lista de `incompatibilidades` (pares como `TOXICO` y `ALIMENTO`,
    validos en los dos sentidos). Dos entregas con clases incompatibles nunca comparten viaje; un
    mismo vehículo puede llevarlas en viajes distintos. Sin incompatibilidades, las clases no
    restringen nada. Usa los tipos de visita de OR-Tools (`addHardTypeIncompatibility`);
  - pausa del chofer a hora fija por vehículo (`pausa`, ej. 13:00 a 14:00): si la ruta está en
    marcha a esa hora, la pausa corta un tramo o una espera, nunca una entrega, y corre los
    horarios siguientes. Cuenta dentro de la jornada. Con varios viajes cae en el que esté en
    marcha;
  - costo por salida de cada vehículo (y de cada viaje), calculado según su tamaño (capacidad,
    peso y volumen máximos respecto del mayor de la flota): equivale a entre 2,5 y 5 km, o entre
    5 y 10 minutos si se optimiza por tiempo. Así el plan no saca un vehículo más para ahorrar
    unos metros y, a igual recorrido, usa el vehículo más chico que alcanza. No requiere datos;
  - omisión penalizada de entregas según su prioridad;
  - balanceo opcional entre rutas;
  - objetivo por distancia o por tiempo.
- **Entregas inalcanzables**: con `permitirPuntosDesconectados` el motor devuelve la mejor
  ruta posible y avisa qué entregas excluyó (motivo `SIN_RUTA`). En modo estricto devuelve
  `RutaImposible`.
- **Confirmación de omisiones**: un plan con entregas omitidas queda en
  `REQUIERE_CONFIRMACION` hasta que se aceptan explícitamente.
- **Reoptimización a mitad de jornada**: replanifica solo las rutas afectadas a partir de la
  posición que indique la API (GPS, depósito de origen o último lugar visitado).
- **Geometría** de cada ruta y tramo en polyline6, con aviso si el proveedor no responde.
- **Serialización** del plan a JSON y vuelta.

## Requisitos

- Java 25
- Maven 3.x
- Al menos un servicio de ruteo: [Valhalla](https://github.com/valhalla/valhalla) y/o
  [OSRM](https://project-osrm.org/). Si se configuran los dos, se usan en cadena: si uno
  falla o deja pares sin ruta, se completa con el otro.

El proyecto es independiente: el `pom.xml` define todas las versiones (OR-Tools, Jackson,
Apache POI, Commons CSV, SLF4J y JUnit) y se publica como `io.github.artinarenas:vrp-engine:1.0.0`.
Para usarlo desde otro proyecto local: `mvn install`.

## Compilar y probar

```bash
mvn compile
mvn test
```

Ejemplo ejecutable sin servicios externos (usa distancias en línea recta):

```bash
mvn -q exec:java -Dexec.mainClass=vrp.engine.ejemplos.EjemploUso
```

## Configuración

`ConfiguracionMotor` lee un archivo `.properties`. Cada clave se puede sobrescribir con una
variable de entorno.

| Propiedad | Variable de entorno | Por defecto | Descripción |
|---|---|---|---|
| `Valhalla.url` | `VALHALLA_URL` | — | URL de Valhalla |
| `Valhalla.costing` | `VALHALLA_COSTING` | `auto` | Perfil de costo de Valhalla |
| `OSRM.url` | `OSRM_URL` | — | URL de OSRM |
| `Ruteo.orden` | `RUTEO_ORDEN` | `valhalla,osrm` | Orden de uso: el primero es el principal; el siguiente calcula solo los pares que el anterior no pudo. Uno que no figura no se usa |
| `Valhalla.multiplicadorTiempo` | `VALHALLA_MULTIPLICADOR_TIEMPO` | `1` | Factor que corrige los tiempos de Valhalla |
| `OSRM.multiplicadorTiempo` | `OSRM_MULTIPLICADOR_TIEMPO` | `1` | Factor que corrige los tiempos de OSRM |
| `Matriz.pedidosSimultaneos` | `MATRIZ_PEDIDOS_SIMULTANEOS` | `4` | Pedidos de matriz a la vez a cada servicio, entre todos los planes |
| `Matriz.tamanoBloque` | `MATRIZ_TAMANO_BLOQUE` | `50` | Puntos por bloque al pedir la matriz |
| `Http.timeoutSeg` | `HTTP_TIMEOUT_SEG` | `30` | Timeout de las llamadas HTTP |
| `Solver.objetivo` | `SOLVER_OBJETIVO` | `DISTANCIA` | `DISTANCIA` o `TIEMPO` |
| `Solver.tiempoLimiteSeg` | `SOLVER_TIEMPO_LIMITE` | `40` | Tope de búsqueda; el solver termina antes si deja de mejorar |
| `Solver.penalizacionBase` | `SOLVER_PENALIZACION_BASE` | `10000000` | Costo base de omitir una entrega |
| `Solver.coeficienteBalanceo` | `SOLVER_COEFICIENTE_BALANCEO` | `0` | Peso del balanceo entre rutas (0 = sin balanceo) |
| `Solver.permitirPuntosDesconectados` | `SOLVER_PERMITIR_PUNTOS_DESCONECTADOS` | `true` | Omitir entregas sin ruta en vez de fallar |

Hay que configurar al menos `Valhalla.url` u `OSRM.url`.

```properties
Valhalla.url=http://localhost:8002
OSRM.url=http://localhost:5000
Solver.objetivo=DISTANCIA
Solver.tiempoLimiteSeg=40
```

## Uso

```java
VrpEngine motor = VrpEngine.crear(ConfiguracionMotor.desdeArchivo(Path.of("vrp.properties")));

// 1. Armar o leer el problema.
Deposito deposito = VrpEngine.deposito("D1", "Central", new Coordenada(-34.60, -58.50),
        LocalTime.of(6, 0), LocalTime.of(20, 0), 15);
Entrega entrega = VrpEngine.entrega("E1", "Cliente 1", new Coordenada(-34.61, -58.51),
        2, 5, null, 1);
Vehiculo vehiculo = VrpEngine.vehiculo("V1", "Camión 1", 10,
        LocalTime.of(8, 0), LocalTime.of(18, 0), "D1", "D1", 1);
ProblemaVRP problema = new ProblemaVRP(LocalDate.now(), List.of(deposito),
        List.of(entrega), List.of(vehiculo));

// 2. Planificar.
switch (motor.planificar(problema, true)) {
    case PlanGenerado g -> {
        PlanDeRuteo plan = g.plan();
        if (plan.estado() == EstadoPlan.REQUIERE_CONFIRMACION) {
            // Mostrar plan.omisiones() al usuario y confirmar las aceptadas.
            plan = motor.confirmar(plan, Set.of("E1"));
        }
        String json = motor.codificarPlan(plan);
    }
    case RutaImposible r -> { /* r.errores(): pares sin ruta */ }
    case ProveedorNoDisponible p -> { /* Valhalla/OSRM no respondieron */ }
    case ProblemaInvalido i -> { /* i.errores(): datos inválidos */ }
}
```

También se puede leer el problema desde un archivo con
`motor.leerArchivo(path, contexto)` o desde JSON con `motor.leerJson(json, contexto)`. El
`ContextoOperativo` aporta fecha, depósitos y vehículos cuando el archivo solo trae entregas.

### Reoptimización

```java
CambiosJornada cambios = new CambiosJornada(
        LocalDateTime.now(),
        List.of(new PosicionVehiculo("V1", new Coordenada(-34.605, -58.505), LocalDateTime.now())),
        List.of(),          // modificaciones de entregas (ventana horaria, prioridad)
        List.of("E3"),      // entregas que vuelven al depósito
        List.of());         // reprogramaciones
ResultadoPlanificacion resultado = motor.reoptimizar(plan, cambios);
```

- Solo se recalculan las rutas afectadas; las paradas entregadas o canceladas se conservan.
- El viaje en curso de cada vehículo sale de la posición indicada, a la hora `ahora`. Elegir
  esa posición (GPS, depósito de origen o último lugar visitado) es responsabilidad de la API;
  si no la manda, el motor usa la última parada cerrada de ese viaje o su origen.
- Si cambia un viaje de un vehículo con varios viajes, los viajes siguientes también se
  replanifican: salen del depósito cuando vuelve el anterior más la estadía, y pueden
  reordenarse u omitir entregas que ya no entran.
- Las entregas en `devolverADeposito` salen del plan: siguen en el vehículo hasta el depósito y
  no participan en la reoptimización.

## Resultados

| Resultado | Cuándo |
|---|---|
| `PlanGenerado` | Se armó un plan. Su estado es `VALIDO`, o `REQUIERE_CONFIRMACION` si hay omisiones. |
| `RutaImposible` | Falta una ruta necesaria (en modo estricto, o entre inicio y fin de un vehículo). |
| `ProveedorNoDisponible` | Ningún servicio de ruteo pudo calcular la matriz. |
| `ProblemaInvalido` | Los datos de entrada no pasan la validación (por ejemplo, un depósito que abre después de cerrar). |

Motivos de omisión de una entrega: `SIN_RUTA`, `CAPACIDAD_INDIVIDUAL`,
`VENTANA_HORARIA_IMPOSIBLE`, `RESTRICCIONES_COMBINADAS` y `SIN_SOLUCION`.

## Estructura

```
src/main/java/vrp/engine/
├── config/     Configuración del motor (properties y variables de entorno)
├── ejemplos/   Ejemplo ejecutable y servicio de ejemplo
├── io/         Lectores de JSON, CSV, Excel y XML, y validación
├── model/      Depósito, entrega, vehículo, coordenada, ventana horaria
├── plan/       Plan de ruteo, rutas, paradas, omisiones y advertencias
├── resultado/  Resultados de lectura y de planificación
├── routing/    Clientes de Valhalla y OSRM, matriz y geometría
├── service/    VrpEngine (fachada), planificador, reoptimizador y armado del plan
├── solver/     Modelo de ruteo, filtros y solver OR-Tools
└── util/       Polyline6 y utilidades de tiempo
```

La entrada principal es `vrp.engine.service.VrpEngine`.
