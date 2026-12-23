package vrp.engine.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.EstadoParada;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.plan.Advertencia;
import vrp.engine.plan.EstadoPlan;
import vrp.engine.plan.MotivoOmision;
import vrp.engine.plan.Omision;
import vrp.engine.plan.Parada;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.plan.TipoAdvertencia;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.routing.RouteGeometryProvider;
import vrp.engine.routing.RoutingException;
import vrp.engine.solver.ArcosRelevantes;
import vrp.engine.solver.ModeloRuteo;
import vrp.engine.solver.RutaNodos;
import vrp.engine.solver.Simulador;
import vrp.engine.solver.SolucionVrp;
import vrp.engine.util.Polyline6;

final class ConstructorPlan {

    private ConstructorPlan() {
    }

    /**
     * Arma el plan final: rutas con ETA y polilíneas, omisiones, advertencias y totales.
     *
     * @param omisionesExtra omisiones detectadas antes del solver (por ejemplo, entregas sin ruta);
     *                       se informan igual que las del solver para que el plan quede en
     *                       {@code REQUIERE_CONFIRMACION} y el usuario deba aceptarlas.
     */
    static PlanDeRuteo construir(ProblemaVRP problema,
                                 ModeloRuteo modelo,
                                 MatrizRuteo matriz,
                                 SolucionVrp solucion,
                                 RouteGeometryProvider geometria,
                                 int version,
                                 List<Omision> omisionesExtra) {
        LocalDate fecha = problema.fecha();
        List<RutaVehiculo> rutas = new ArrayList<>();
        List<Advertencia> advertencias = new ArrayList<>();
        String fallaGeometria = null;
        double distanciaTotal = 0;
        long duracionTotal = 0;

        long[] regresos = new long[modelo.vehiculos().size()];
        for (int v = 0; v < modelo.vehiculos().size(); v++) {
            List<Integer> nodos = nodosDe(solucion, v);
            // Un viaje siguiente sale cuando volvió el anterior y pasó la estadía en el depósito.
            long salida = modelo.salidaSeg()[v];
            int anterior = modelo.viajeAnterior()[v];
            if (anterior >= 0) salida = Math.max(salida, regresos[anterior] + modelo.estadiaDepositoSeg(anterior));
            // Los horarios se calculan con la matriz, respetando la espera por ventanas horarias.
            Simulador.Resultado sim = Simulador.simular(modelo, matriz, v, nodos, salida);
            regresos[v] = sim.regresoSeg();

            Coordenada origen = modelo.coordenadas().get(modelo.inicios()[v]);
            Coordenada destino = modelo.coordenadas().get(modelo.fines()[v]);
            List<Coordenada> puntos = new ArrayList<>();
            puntos.add(origen);
            for (int nodo : nodos) puntos.add(modelo.coordenadas().get(nodo));
            puntos.add(destino);

            // Las polilíneas son opcionales: si el proveedor falla se informa con una advertencia.
            List<String> tramos = null;
            String polilineaRuta = null;
            if (geometria != null && (puntos.size() > 2 || !origen.equals(destino))) {
                try {
                    List<String> obtenidos = geometria.tramos(puntos);
                    // El contrato del proveedor es una polilínea por tramo; si no lo cumple se descarta.
                    if (obtenidos != null && obtenidos.size() == puntos.size() - 1) {
                        // Se valida al unirlas: una polilínea mal formada descarta la geometría.
                        polilineaRuta = unir(obtenidos);
                        tramos = obtenidos;
                    } else {
                        fallaGeometria = "el proveedor devolvio " + (obtenidos == null ? "null" : obtenidos.size())
                                + " tramos para " + (puntos.size() - 1) + " tramos esperados";
                    }
                } catch (RoutingException e) {
                    fallaGeometria = e.getMessage();
                } catch (IllegalArgumentException e) {
                    fallaGeometria = "el proveedor devolvio una polilinea invalida: " + e.getMessage();
                }
            }

            List<Parada> paradas = new ArrayList<>();
            for (int k = 0; k < sim.pasos().size(); k++) {
                Simulador.Paso paso = sim.pasos().get(k);
                paradas.add(Parada.entrega(k + 1, modelo.entregaDeNodo(paso.nodo()), EstadoParada.PENDIENTE,
                        aFecha(fecha, paso.inicioServicioSeg()), paso.distanciaM(), paso.duracionSeg(),
                        tramos == null ? null : tramos.get(k)));
            }

            String polRegreso = tramos == null ? null : tramos.get(tramos.size() - 1);
            rutas.add(new RutaVehiculo(
                    modelo.vehiculos().get(v), origen, null, destino,
                    aFecha(fecha, sim.salidaSeg()), aFecha(fecha, sim.regresoSeg()),
                    paradas, sim.distanciaRegresoM(), sim.duracionRegresoSeg(), polRegreso,
                    polilineaRuta,
                    sim.distanciaTotalM(), sim.duracionTotalSeg()));
            distanciaTotal += sim.distanciaTotalM();
            duracionTotal += sim.duracionTotalSeg();
        }

        // Cada entrega que el solver dejó afuera se informa con su motivo probable.
        List<Omision> omisiones = new ArrayList<>();
        for (int nodo : solucion.omitidos()) {
            omisiones.add(diagnosticar(modelo, matriz, nodo, solucion, regresos));
        }
        // Las omisiones previas al solver (sin ruta) se suman para que cuenten en el estado del plan.
        if (omisionesExtra != null) omisiones.addAll(omisionesExtra);

        if (fallaGeometria != null) {
            advertencias.add(new Advertencia(TipoAdvertencia.GEOMETRIA_NO_DISPONIBLE,
                    "No se pudieron obtener las polilineas: " + fallaGeometria, List.of()));
        }
        if (!omisiones.isEmpty()) {
            advertencias.add(new Advertencia(TipoAdvertencia.OMISION_DE_ENTREGAS,
                    omisiones.size() + (omisiones.size() == 1 ? " entrega quedó" : " entregas quedaron")
                            + " fuera de las rutas. Revisalas antes de confirmar",
                    omisiones.stream().map(Omision::entregaId).toList()));
        }

        // Con omisiones el plan no es válido hasta que el usuario las acepte.
        EstadoPlan estado = omisiones.isEmpty() ? EstadoPlan.VALIDO : EstadoPlan.REQUIERE_CONFIRMACION;
        return new PlanDeRuteo(version, fecha, estado, problema.depositos(), rutas, omisiones, advertencias,
                distanciaTotal, duracionTotal);
    }

    /** Nodos que visita un vehículo según la solución. */
    private static List<Integer> nodosDe(SolucionVrp solucion, int vehiculo) {
        for (RutaNodos r : solucion.rutas()) {
            if (r.vehiculo() == vehiculo) return r.nodos();
        }
        return List.of();
    }

    /** Convierte segundos desde las 00:00 en fecha y hora. */
    private static LocalDateTime aFecha(LocalDate fecha, long segundos) {
        return fecha.atStartOfDay().plusSeconds(segundos);
    }

    /** Une las polilíneas de los tramos en una sola, sin repetir puntos. */
    private static String unir(List<String> tramos) {
        List<Coordenada> todos = new ArrayList<>();
        for (String t : tramos) {
            for (Coordenada c : Polyline6.decodificar(t)) {
                if (todos.isEmpty() || !todos.get(todos.size() - 1).equals(c)) todos.add(c);
            }
        }
        return Polyline6.codificar(todos);
    }

    /** El mayor de dos límites; SIN_LIMITE gana a cualquier valor. */
    private static long maximoLimite(long actual, long limite) {
        if (actual == ModeloRuteo.SIN_LIMITE || limite == ModeloRuteo.SIN_LIMITE) return ModeloRuteo.SIN_LIMITE;
        return Math.max(actual, limite);
    }

    /**
     * Explica que medida no entra. Cada medida se compara con el mayor vehiculo compatible en esa medida:
     * puede que ninguna supere su maximo por separado y aun asi ningun vehiculo tenga todas a la vez.
     */
    private static String excesoDeCarga(Entrega e, long demanda, long capacidadMaxima, long pesoG, long pesoMaxG,
                                        long volumenCm3, long volumenMaxCm3) {
        List<String> partes = new ArrayList<>();
        if (demanda > capacidadMaxima) {
            partes.add("la demanda (" + demanda + ") supera la capacidad del vehiculo mayor (" + capacidadMaxima + ")");
        }
        if (pesoMaxG != ModeloRuteo.SIN_LIMITE && pesoG > pesoMaxG) {
            partes.add("el peso (" + kg(pesoG) + " kg) supera el del vehiculo que mas carga (" + kg(pesoMaxG) + " kg)");
        }
        if (volumenMaxCm3 != ModeloRuteo.SIN_LIMITE && volumenCm3 > volumenMaxCm3) {
            partes.add("el volumen (" + m3(volumenCm3) + " m3) supera el del vehiculo mas grande ("
                    + m3(volumenMaxCm3) + " m3)");
        }
        if (partes.isEmpty()) {
            return "Ningun vehiculo admite a la vez la demanda, el peso y el volumen de la entrega " + e.id();
        }
        String texto = String.join("; ", partes);
        return Character.toUpperCase(texto.charAt(0)) + texto.substring(1);
    }

    private static String kg(long gramos) {
        return java.math.BigDecimal.valueOf(gramos, 3).stripTrailingZeros().toPlainString();
    }

    private static String m3(long cm3) {
        return java.math.BigDecimal.valueOf(cm3, 6).stripTrailingZeros().toPlainString();
    }

    /** Cuántas entregas incompatibles se nombran, como mucho, en el detalle de una omisión. */
    private static final int MAX_INCOMPATIBLES_EN_DETALLE = 5;

    /** Explica de forma aproximada por qué una entrega quedó omitida. */
    private static Omision diagnosticar(ModeloRuteo m, MatrizRuteo mat, int nodo, SolucionVrp solucion,
                                        long[] regresos) {
        Entrega e = m.entregaDeNodo(nodo);
        if (solucion.sinSolucion()) {
            return new Omision(e.id(), MotivoOmision.SIN_SOLUCION, "El solver no encontro una solucion factible");
        }

        // Solo cuentan los vehículos que cumplen los requisitos de la entrega.
        boolean compatible = false;
        boolean entra = false;
        long capacidadMaxima = 0;
        long pesoMaximo = 0;
        long volumenMaximo = 0;
        for (int v = 0; v < m.vehiculos().size(); v++) {
            if (!m.puedeLlevar(v, nodo)) continue;
            compatible = true;
            entra |= m.entraSola(v, nodo);
            capacidadMaxima = Math.max(capacidadMaxima, m.capacidad()[v]);
            pesoMaximo = maximoLimite(pesoMaximo, m.pesoMaxG(v));
            volumenMaximo = maximoLimite(volumenMaximo, m.volumenMaxCm3(v));
        }
        if (!compatible) {
            return new Omision(e.id(), MotivoOmision.SIN_VEHICULO_COMPATIBLE,
                    "Ningun vehiculo tiene las habilitaciones requeridas: " + String.join(", ", e.requisitos()));
        }
        if (!entra) {
            return new Omision(e.id(), MotivoOmision.CAPACIDAD_INDIVIDUAL,
                    excesoDeCarga(e, m.demanda()[nodo], capacidadMaxima, m.pesoG(nodo), pesoMaximo,
                            m.volumenCm3(nodo), volumenMaximo));
        }

        // Prueba si algún vehículo podría llegar a tiempo y volver dentro de su jornada.
        boolean alcanzable = false;
        for (int v = 0; v < m.vehiculos().size() && !alcanzable; v++) {
            if (!m.puedeLlevar(v, nodo) || !m.entraSola(v, nodo)) continue;
            long llegada = m.salidaSeg()[v] + mat.tiemposSeg()[m.inicios()[v]][nodo];
            long inicio = Math.max(llegada, m.desdeSeg()[nodo]);
            if (inicio > m.hastaSeg()[nodo]) continue;
            long fin = inicio + m.servicioSeg()[nodo] + mat.tiemposSeg()[nodo][m.fines()[v]];
            if (m.limiteSeg()[v] >= 0 && fin > m.limiteSeg()[v]) continue;
            alcanzable = true;
        }
        if (!alcanzable) {
            return new Omision(e.id(), MotivoOmision.VENTANA_HORARIA_IMPOSIBLE,
                    "Ningun vehiculo llega dentro de la ventana horaria y de su jornada");
        }
        // Si le falta ruta con otra entrega, ese hueco es la causa más probable.
        List<String> sinRuta = new ArrayList<>();
        for (int otro = m.primerNodoEntrega(); otro < m.nodos(); otro++) {
            if (otro != nodo && (ArcosRelevantes.prohibido(mat, nodo, otro) || ArcosRelevantes.prohibido(mat, otro, nodo))) {
                sinRuta.add(m.entregaDeNodo(otro).id());
            }
        }
        if (!sinRuta.isEmpty()) {
            return new Omision(e.id(), MotivoOmision.SIN_RUTA,
                    "Sin ruta valida entre la entrega " + e.id() + " y las entregas " + String.join(", ", sinRuta));
        }
        if (habiaLugar(m, mat, nodo, solucion, regresos)) {
            return new Omision(e.id(), MotivoOmision.TIEMPO_INSUFICIENTE,
                    "Hay lugar en alguna ruta, pero no alcanzó el tiempo de cálculo para ubicarla. "
                            + "Volvé a generar el plan con menos pedidos");
        }
        String detalle = "No entra en ninguna ruta sin violar capacidad, ventanas o jornada junto con el resto de las entregas";
        List<String> incompatibles = new ArrayList<>();
        for (int otro = m.primerNodoEntrega(); otro < m.nodos(); otro++) {
            if (otro != nodo && m.incompatibles(nodo, otro)) incompatibles.add(m.entregaDeNodo(otro).id());
        }
        if (!incompatibles.isEmpty()) {
            int mostradas = Math.min(incompatibles.size(), MAX_INCOMPATIBLES_EN_DETALLE);
            detalle += ". Ademas no puede compartir viaje con " + incompatibles.size() + " entrega(s) por su clase de carga ("
                    + String.join(", ", e.clases()) + "): " + String.join(", ", incompatibles.subList(0, mostradas))
                    + (incompatibles.size() > mostradas ? ", ..." : "");
        }
        return new Omision(e.id(), MotivoOmision.RESTRICCIONES_COMBINADAS, detalle);
    }

    /** Verdadero si la entrega entra tal cual en alguna de las rutas ya armadas, o en un vehiculo sin usar. */
    private static boolean habiaLugar(ModeloRuteo m, MatrizRuteo mat, int nodo, SolucionVrp solucion, long[] regresos) {
        for (int v = 0; v < m.vehiculos().size(); v++) {
            if (!m.puedeLlevar(v, nodo) || siguienteEnUso(m, solucion, v)) continue;
            int anterior = m.viajeAnterior()[v];
            long salida = m.salidaSeg()[v];
            if (anterior >= 0) {
                if (nodosDe(solucion, anterior).isEmpty()) continue;
                salida = Math.max(salida, regresos[anterior] + m.estadiaDepositoSeg(anterior));
            }
            if (m.salidaMaxSeg()[v] != ModeloRuteo.SIN_LIMITE && salida > m.salidaMaxSeg()[v]) continue;
            List<Integer> ruta = new ArrayList<>(nodosDe(solucion, v));
            if (!entraLaCarga(m, v, ruta, nodo)) continue;
            for (int lugar = 0; lugar <= ruta.size(); lugar++) {
                ruta.add(lugar, nodo);
                if (enHorario(m, Simulador.simular(m, mat, v, ruta, salida), v)) return true;
                ruta.remove(lugar);
            }
        }
        return false;
    }

    /** Alargar un viaje corre los que siguen: con uno en uso no se puede afirmar que haya lugar. */
    private static boolean siguienteEnUso(ModeloRuteo m, SolucionVrp solucion, int vehiculo) {
        for (int v = 0; v < m.vehiculos().size(); v++) {
            if (m.viajeAnterior()[v] == vehiculo && !nodosDe(solucion, v).isEmpty()) return true;
        }
        return false;
    }

    private static boolean entraLaCarga(ModeloRuteo m, int v, List<Integer> ruta, int nodo) {
        long unidades = m.demanda()[nodo];
        long peso = m.pesoG(nodo);
        long volumen = m.volumenCm3(nodo);
        for (int otro : ruta) {
            if (m.incompatibles(nodo, otro)) return false;
            unidades += m.demanda()[otro];
            peso += m.pesoG(otro);
            volumen += m.volumenCm3(otro);
        }
        return unidades <= m.capacidad()[v]
                && (m.pesoMaxG(v) == ModeloRuteo.SIN_LIMITE || peso <= m.pesoMaxG(v))
                && (m.volumenMaxCm3(v) == ModeloRuteo.SIN_LIMITE || volumen <= m.volumenMaxCm3(v));
    }

    private static boolean enHorario(ModeloRuteo m, Simulador.Resultado viaje, int v) {
        if (m.salidaMaxSeg()[v] != ModeloRuteo.SIN_LIMITE && viaje.salidaSeg() > m.salidaMaxSeg()[v]) return false;
        if (m.limiteSeg()[v] != ModeloRuteo.SIN_LIMITE && viaje.regresoSeg() > m.limiteSeg()[v]) return false;
        return viaje.pasos().stream().allMatch(p -> p.inicioServicioSeg() <= m.hastaSeg()[p.nodo()]);
    }
}
