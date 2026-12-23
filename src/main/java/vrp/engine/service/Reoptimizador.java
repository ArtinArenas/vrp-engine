package vrp.engine.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.EstadoParada;
import vrp.engine.model.PosicionVehiculo;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.plan.Advertencia;
import vrp.engine.plan.EstadoPlan;
import vrp.engine.plan.Omision;
import vrp.engine.plan.Parada;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.plan.TipoAdvertencia;
import vrp.engine.resultado.ErrorLectura;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.resultado.ProblemaInvalido;
import vrp.engine.resultado.ResultadoFase2;
import vrp.engine.resultado.ResultadoPlanificacion;
import vrp.engine.resultado.RutaImposible;
import vrp.engine.resultado.ProveedorNoDisponible;
import vrp.engine.routing.FuenteTiempos;
import vrp.engine.solver.ParametrosSolver;

public final class Reoptimizador {

    private final Planificador planificador;

    public Reoptimizador(Planificador planificador) {
        this.planificador = planificador;
    }

    /** Recalcula solo las rutas afectadas por los cambios; las demás quedan idénticas. */
    public ResultadoPlanificacion reoptimizar(PlanDeRuteo original, CambiosJornada cambios) {
        return reoptimizar(original, cambios, planificador.parametros());
    }

    /** Igual que {@link #reoptimizar(PlanDeRuteo, CambiosJornada)}, con otros parámetros (objetivo, tiempo). */
    public ResultadoPlanificacion reoptimizar(PlanDeRuteo original, CambiosJornada cambios,
                                              ParametrosSolver parametros) {
        List<ErrorLectura> errores = validar(original, cambios);
        if (!errores.isEmpty()) return new ProblemaInvalido(errores);

        // Las acciones de la web se convierten en estados antes de recalcular.
        PlanDeRuteo plan = aplicarAcciones(original, cambios);
        Map<String, ModificacionEntrega> modificaciones = new HashMap<>();
        modificacionesEfectivas(cambios).forEach(m -> modificaciones.put(m.entregaId(), m));

        // Solo se recalculan las rutas afectadas y los viajes siguientes del mismo vehículo.
        Set<Integer> aRecalcular = rutasARecalcular(plan, modificaciones);
        if (aRecalcular.isEmpty()) return new PlanGenerado(plan);

        long ahoraSeg = segundosDelDia(plan, cambios.ahora());
        Map<Integer, Coordenada> posiciones = posicionesActuales(plan, cambios);
        Map<Integer, Integer> anteriores = viajesAnteriores(plan);
        Set<Integer> enCurso = viajesEnCurso(plan);

        // La clave es la posición de la ruta en el plan, no el id del vehículo: un vehículo con
        // maxViajes > 1 aparece en varias rutas con el mismo id y no deben pisarse entre sí.
        Map<Integer, PlanDeRuteo> parciales = new LinkedHashMap<>();
        Map<Integer, Coordenada> posicionesUsadas = new HashMap<>();
        for (int indice = 0; indice < plan.rutas().size(); indice++) {
            if (!aRecalcular.contains(indice)) continue;
            RutaVehiculo ruta = plan.rutas().get(indice);

            ProblemaVRP sub = subproblema(plan, ruta, modificaciones);

            // El problema ya debe tener coordenadas; si alguna entrega modificada perdió coordenadas, es error.
            if (!sub.geocodificado()) {
                return new RutaImposible(List.of());
            }

            Map<String, Coordenada> posicionPorVehiculo;
            long salidaSeg;
            Integer anterior = anteriores.get(indice);
            if (enCurso.contains(indice) || anterior == null) {
                // El viaje en curso (o el próximo) parte de la posición actual, ahora.
                Coordenada posicion = posiciones.get(indice);
                posicionPorVehiculo = posicion == null ? Map.of() : Map.of(ruta.vehiculo().id(), posicion);
                posicionesUsadas.put(indice, posicion);
                salidaSeg = ahoraSeg;
            } else {
                // Un viaje siguiente sale del depósito cuando volvió el anterior y pasó la estadía.
                RutaVehiculo previa = parciales.containsKey(anterior)
                        ? parciales.get(anterior).rutas().get(0)
                        : plan.rutas().get(anterior);
                posicionPorVehiculo = Map.of();
                salidaSeg = Math.max(ahoraSeg, segundosDelDia(plan, previa.regreso()) + estadiaSeg(plan, ruta.vehiculo()));
            }
            ResultadoFase2 fase2 = planificador.planificarConParametros(sub, posicionPorVehiculo, salidaSeg,
                    plan.version() + 1, parametros);
            if (!(fase2 instanceof PlanGenerado generado)) return fase2;
            parciales.put(indice, generado.plan());
        }

        // Recién con todas las rutas resueltas se arma el plan nuevo: se aplica todo o nada.
        return new PlanGenerado(fusionar(plan, parciales, posicionesUsadas));
    }

    /**
     * Rutas a recalcular: las afectadas y, por cada una, los viajes siguientes del mismo vehículo,
     * porque su hora de salida depende del regreso del viaje anterior.
     */
    private static Set<Integer> rutasARecalcular(PlanDeRuteo plan, Map<String, ModificacionEntrega> modificaciones) {
        Set<Integer> resultado = new LinkedHashSet<>();
        Set<String> vehiculosAfectados = new HashSet<>();
        for (int indice = 0; indice < plan.rutas().size(); indice++) {
            RutaVehiculo ruta = plan.rutas().get(indice);
            String id = ruta.vehiculo().id();
            if (afectada(ruta, modificaciones) || vehiculosAfectados.contains(id)) {
                resultado.add(indice);
                vehiculosAfectados.add(id);
            }
        }
        return resultado;
    }

    /** Para cada ruta, el índice del viaje anterior del mismo vehículo (si lo hay). */
    private static Map<Integer, Integer> viajesAnteriores(PlanDeRuteo plan) {
        Map<Integer, Integer> anteriores = new HashMap<>();
        Map<String, Integer> ultimo = new HashMap<>();
        for (int indice = 0; indice < plan.rutas().size(); indice++) {
            String id = plan.rutas().get(indice).vehiculo().id();
            Integer previo = ultimo.put(id, indice);
            if (previo != null) anteriores.put(indice, previo);
        }
        return anteriores;
    }

    /**
     * Viaje en curso de cada vehículo: el primero que todavía tiene paradas por hacer. Si ningún
     * viaje tiene paradas pendientes, el primero de los que quedan sin cerrar.
     */
    private static Set<Integer> viajesEnCurso(PlanDeRuteo plan) {
        Map<String, Integer> enCurso = new LinkedHashMap<>();
        for (int indice = 0; indice < plan.rutas().size(); indice++) {
            RutaVehiculo ruta = plan.rutas().get(indice);
            if (enCurso.containsKey(ruta.vehiculo().id())) continue;
            boolean pendiente = ruta.paradas().stream()
                    .anyMatch(p -> p.entrega() != null && reoptimizable(p));
            if (pendiente) enCurso.put(ruta.vehiculo().id(), indice);
        }
        return new HashSet<>(enCurso.values());
    }

    /** Estadía entre viajes: se carga en el depósito de salida, donde terminan los viajes intermedios. */
    private static long estadiaSeg(PlanDeRuteo plan, Vehiculo v) {
        return plan.depositoSalida(v).estadiaMin() * 60L;
    }

    /** Segundos desde el inicio del día del plan. */
    private static long segundosDelDia(PlanDeRuteo plan, java.time.LocalDateTime momento) {
        return Duration.between(plan.fecha().atStartOfDay(), momento).getSeconds();
    }

    /** Verifica acciones y modificaciones antes de tocar el plan. */
    private static List<ErrorLectura> validar(PlanDeRuteo plan, CambiosJornada cambios) {
        List<ErrorLectura> errores = new ArrayList<>();
        if (plan.fecha() == null) errores.add(new ErrorLectura("plan", "El plan no tiene fecha"));
        if (plan.depositos().isEmpty()) errores.add(new ErrorLectura("plan", "El plan no tiene depositos"));
        if (cambios == null) {
            errores.add(new ErrorLectura("cambios", "Faltan los cambios de la jornada"));
            return errores;
        }
        if (cambios.ahora() == null) errores.add(new ErrorLectura("cambios", "Falta la hora actual"));
        for (RutaVehiculo ruta : plan.rutas()) {
            Vehiculo v = ruta.vehiculo();
            if (plan.depositoSalida(v) == null) {
                errores.add(new ErrorLectura(v.id(), "Deposito de salida inexistente en el plan"));
            }
            if (plan.depositoLlegada(v) == null) {
                errores.add(new ErrorLectura(v.id(), "Deposito de llegada inexistente en el plan"));
            }
        }
        Set<String> devueltas = new LinkedHashSet<>();
        Set<String> reprogramadas = new LinkedHashSet<>();

        for (String id : cambios.devolverADeposito()) {
            if (!devueltas.add(String.valueOf(id))) errores.add(new ErrorLectura(id, "Entrega repetida en devolverADeposito"));
            validarAccion(plan, id, "devolverse al deposito", errores);
        }
        for (Reprogramacion r : cambios.reprogramar()) {
            String id = r.entregaId();
            if (!reprogramadas.add(String.valueOf(id))) errores.add(new ErrorLectura(id, "Entrega repetida en reprogramar"));
            if (devueltas.contains(String.valueOf(id))) errores.add(new ErrorLectura(id, "No se puede devolver y reprogramar la misma entrega"));
            validarAccion(plan, id, "reprogramarse", errores);
        }

        Set<String> vistos = new LinkedHashSet<>();
        for (ModificacionEntrega m : modificacionesEfectivas(cambios)) {
            String id = m.entregaId();
            Parada p = id == null ? null : plan.parada(id).orElse(null);
            if (!vistos.add(String.valueOf(id))) {
                errores.add(new ErrorLectura(id, "Hay mas de una modificacion para la misma entrega"));
            }
            if (p == null) {
                errores.add(new ErrorLectura(id, "La entrega no pertenece a ninguna ruta del plan"));
                continue;
            }
            if (!reoptimizable(p)) {
                errores.add(new ErrorLectura(id, "El estado " + p.estado().name().toLowerCase() + " no admite modificaciones"));
            }
            if (devueltas.contains(id)) errores.add(new ErrorLectura(id, "No se puede modificar una entrega que se devuelve al deposito"));
            if (m.sinCambios()) errores.add(new ErrorLectura(id, "La modificacion no especifica ningun cambio"));
            if (m.prioridad() != null && m.prioridad() < 1) errores.add(new ErrorLectura(id, "La prioridad debe ser mayor o igual a 1"));
            if (m.servicioMin() != null && m.servicioMin() < 0) errores.add(new ErrorLectura(id, "El tiempo de servicio no puede ser negativo"));
            if (m.ventana() != null && m.quitarVentana()) errores.add(new ErrorLectura(id, "No se puede definir y quitar la ventana a la vez"));
        }
        return errores;
    }

    /** Verifica que la entrega exista y esté en un estado que admita la acción. */
    private static void validarAccion(PlanDeRuteo plan, String id, String accion, List<ErrorLectura> errores) {
        Parada p = id == null ? null : plan.parada(id).orElse(null);
        if (p == null) {
            errores.add(new ErrorLectura(id, "La entrega no pertenece a ninguna ruta del plan"));
        } else if (!reoptimizable(p)) {
            errores.add(new ErrorLectura(id, "Una entrega en estado " + p.estado().name().toLowerCase() + " no puede " + accion));
        }
    }

    /** Junta las modificaciones con las ventanas nuevas de las reprogramaciones. */
    private static List<ModificacionEntrega> modificacionesEfectivas(CambiosJornada cambios) {
        List<ModificacionEntrega> todas = new ArrayList<>(cambios.modificaciones());
        for (Reprogramacion r : cambios.reprogramar()) {
            if (r.ventana() != null) todas.add(new ModificacionEntrega(r.entregaId(), r.ventana(), false, null, null));
        }
        return todas;
    }

    /** Pasa a devolver_a_deposito o reprogramado las paradas indicadas en las acciones. */
    private static PlanDeRuteo aplicarAcciones(PlanDeRuteo plan, CambiosJornada cambios) {
        PlanDeRuteo resultado = plan;
        for (String id : cambios.devolverADeposito()) {
            resultado = resultado.conParadaCambiada(id, p -> p.conOrdenYEstado(p.orden(), EstadoParada.DEVOLVER_A_DEPOSITO));
        }
        for (Reprogramacion r : cambios.reprogramar()) {
            resultado = resultado.conParadaCambiada(r.entregaId(), p -> p.conOrdenYEstado(p.orden(), EstadoParada.REPROGRAMADO));
        }
        return resultado;
    }

    /** Solo las paradas pendientes, en camino o reprogramadas se recalculan. */
    private static boolean reoptimizable(Parada p) {
        return switch (p.estado()) {
            case PENDIENTE, EN_CAMINO, REPROGRAMADO -> true;
            case ENTREGADO, CANCELADO, DEVOLVER_A_DEPOSITO -> false;
        };
    }

    /** Una ruta se recalcula si tiene una devolución, una reprogramación o una modificación. */
    private static boolean afectada(RutaVehiculo ruta, Map<String, ModificacionEntrega> modificaciones) {
        for (Parada p : ruta.paradas()) {
            if (p.entrega() == null) continue;
            if (p.estado() == EstadoParada.DEVOLVER_A_DEPOSITO || p.estado() == EstadoParada.REPROGRAMADO) return true;
            if (modificaciones.containsKey(p.entrega().id())) return true;
        }
        return false;
    }

    /** Problema de un solo vehículo con sus paradas reoptimizables y sus depósitos. */
    private static ProblemaVRP subproblema(PlanDeRuteo plan, RutaVehiculo ruta,
                                           Map<String, ModificacionEntrega> modificaciones) {
        Vehiculo original = ruta.vehiculo();
        // A mitad de jornada solo queda un viaje por delante: se reoptimiza como un solo turno.
        Vehiculo vehiculo = original.con(original.depositoLlegadaId(), 1);
        ProblemaVRP base = new ProblemaVRP(plan.fecha(), plan.depositos(), List.of(), List.of(vehiculo));
        Deposito salida = base.depositoSalida(vehiculo);
        Deposito llegada = base.depositoLlegada(vehiculo);
        List<Deposito> depositos = new ArrayList<>();
        depositos.add(salida);
        if (!llegada.id().equals(salida.id())) depositos.add(llegada);

        List<Entrega> pendientes = new ArrayList<>();
        for (Parada p : ruta.paradas()) {
            if (p.entrega() != null && reoptimizable(p)) {
                pendientes.add(aplicar(p.entrega(), modificaciones.get(p.entrega().id())));
            }
        }
        return new ProblemaVRP(plan.fecha(), depositos, pendientes, List.of(vehiculo));
    }

    /** Aplica a la entrega los cambios de la modificación. */
    private static Entrega aplicar(Entrega e, ModificacionEntrega m) {
        if (m == null) return e;
        return new Entrega(e.id(), e.nombre(),
                e.coordenada(),
                e.demanda(),
                m.servicioMin() != null ? m.servicioMin() : e.servicioMin(),
                m.quitarVentana() ? null : (m.ventana() != null ? m.ventana() : e.ventana()),
                m.prioridad() != null ? m.prioridad() : e.prioridad(),
                e.requisitos(), e.pesoKg(), e.volumenM3(), e.clases());
    }

    /**
     * Posición de partida de cada ruta (por índice): GPS reportado del vehículo, última guardada
     * de esa ruta, su última parada cerrada o su origen.
     */
    private static Map<Integer, Coordenada> posicionesActuales(PlanDeRuteo plan, CambiosJornada cambios) {
        Map<String, PosicionVehiculo> reportadas = new HashMap<>();
        for (PosicionVehiculo p : cambios.posiciones()) {
            PosicionVehiculo previa = reportadas.get(p.vehiculoId());
            if (previa == null || previa.reportadaEn() == null
                    || (p.reportadaEn() != null && p.reportadaEn().isAfter(previa.reportadaEn()))) {
                reportadas.put(p.vehiculoId(), p);
            }
        }

        Map<Integer, Coordenada> salida = new LinkedHashMap<>();
        for (int indice = 0; indice < plan.rutas().size(); indice++) {
            RutaVehiculo ruta = plan.rutas().get(indice);
            String id = ruta.vehiculo().id();
            if (reportadas.containsKey(id)) {
                salida.put(indice, reportadas.get(id).coordenada());
            } else if (ruta.posicionActual() != null) {
                salida.put(indice, ruta.posicionActual());
            } else {
                // Sin GPS ni posición guardada se usa la última parada cerrada, o el origen.
                Coordenada ultima = null;
                for (Parada p : ruta.paradas()) {
                    if (p.entrega() != null
                            && (p.estado() == EstadoParada.ENTREGADO || p.estado() == EstadoParada.CANCELADO)) {
                        ultima = p.entrega().coordenada();
                    }
                }
                salida.put(indice, ultima != null ? ultima : ruta.origen());
            }
        }
        return salida;
    }

    /** Arma el plan nuevo reemplazando solo las rutas recalculadas. */
    private static PlanDeRuteo fusionar(PlanDeRuteo anterior,
                                        Map<Integer, PlanDeRuteo> parciales,
                                        Map<Integer, Coordenada> posiciones) {
        List<RutaVehiculo> rutas = new ArrayList<>();
        List<Omision> nuevasOmisiones = new ArrayList<>();
        for (int indice = 0; indice < anterior.rutas().size(); indice++) {
            RutaVehiculo vieja = anterior.rutas().get(indice);
            PlanDeRuteo parcial = parciales.get(indice);
            if (parcial == null) {
                rutas.add(vieja);
                continue;
            }
            // Solo el viaje en curso tiene posición de partida; un viaje siguiente todavía no salió.
            rutas.add(fusionarRuta(vieja, parcial.rutas().get(0), posiciones.containsKey(indice),
                    posiciones.get(indice)));
            nuevasOmisiones.addAll(parcial.omisiones());
        }
        List<FuenteTiempos> fuentes = parciales.values().stream().flatMap(p -> p.fuentes().stream()).toList();
        return armar(anterior, rutas, nuevasOmisiones, fuentes);
    }

    /**
     * Lleva las rutas recalculadas a un plan que cambió mientras se calculaba (por ejemplo, porque otro
     * chofer entregó). Sirve si los vehículos recalculados siguen igual que cuando se empezó.
     *
     * @param previo      plan con el que se hizo el cálculo
     * @param recalculado resultado de reoptimizar {@code previo}
     * @param vigente     plan actual
     * @return el plan vigente con las rutas nuevas; vacío si hay que calcular de nuevo
     */
    public static Optional<PlanDeRuteo> injertar(PlanDeRuteo previo, PlanDeRuteo recalculado, PlanDeRuteo vigente) {
        int n = previo.rutas().size();
        if (recalculado.rutas().size() != n || vigente.rutas().size() != n
                || !previo.depositos().equals(vigente.depositos())) return Optional.empty();
        Set<String> recalculados = new HashSet<>();
        for (int i = 0; i < n; i++) {
            if (!previo.rutas().get(i).equals(recalculado.rutas().get(i))) {
                recalculados.add(previo.rutas().get(i).vehiculo().id());
            }
        }
        List<RutaVehiculo> rutas = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            RutaVehiculo antes = previo.rutas().get(i);
            RutaVehiculo ahora = vigente.rutas().get(i);
            if (!antes.vehiculo().id().equals(ahora.vehiculo().id())) return Optional.empty();
            if (!recalculados.contains(antes.vehiculo().id())) {
                rutas.add(ahora);
                continue;
            }
            // Todos los viajes del vehículo cuentan: la salida de uno depende del regreso del anterior.
            if (!antes.equals(ahora)) return Optional.empty();
            rutas.add(recalculado.rutas().get(i));
        }
        List<Omision> nuevas = recalculado.omisiones().stream()
                .filter(o -> !previo.omisiones().contains(o)).toList();
        return Optional.of(armar(vigente, rutas, nuevas, fuentesAgregadas(previo, recalculado)));
    }

    /** Lo que el recálculo sumó a los proveedores del plan. */
    private static List<FuenteTiempos> fuentesAgregadas(PlanDeRuteo previo, PlanDeRuteo recalculado) {
        List<FuenteTiempos> agregadas = new ArrayList<>();
        for (FuenteTiempos f : recalculado.fuentes()) {
            long antes = previo.fuentes().stream()
                    .filter(p -> p.proveedor().equals(f.proveedor()) && p.multiplicador() == f.multiplicador())
                    .mapToLong(FuenteTiempos::pares).sum();
            if (f.pares() > antes) agregadas.add(new FuenteTiempos(f.proveedor(), f.multiplicador(), f.pares() - antes));
        }
        return agregadas;
    }

    /** Versión siguiente del plan con estas rutas: rehace totales, omisiones, advertencias y estado. */
    private static PlanDeRuteo armar(PlanDeRuteo anterior, List<RutaVehiculo> rutas, List<Omision> nuevasOmisiones,
                                     List<FuenteTiempos> fuentes) {
        List<Omision> omisiones = new ArrayList<>(anterior.omisiones());
        // Las advertencias de omisiones se regeneran; las de geometría de rutas intactas se conservan.
        List<Advertencia> advertencias = new ArrayList<>(anterior.advertencias().stream()
                .filter(a -> a.tipo() != TipoAdvertencia.OMISION_DE_ENTREGAS)
                .toList());
        omisiones.addAll(nuevasOmisiones);

        if (!omisiones.isEmpty()) {
            advertencias.add(new Advertencia(TipoAdvertencia.OMISION_DE_ENTREGAS,
                    omisiones.size() + (omisiones.size() == 1 ? " entrega quedó" : " entregas quedaron")
                            + " fuera de las rutas. Revisalas antes de confirmar",
                    omisiones.stream().map(Omision::entregaId).toList()));
        }

        double distancia = 0;
        long duracion = 0;
        for (RutaVehiculo r : rutas) {
            distancia += r.distanciaTotalM();
            duracion += r.duracionTotalSeg();
        }

        // Solo las omisiones nuevas exigen una nueva confirmación.
        EstadoPlan estado;
        if (!nuevasOmisiones.isEmpty()) estado = EstadoPlan.REQUIERE_CONFIRMACION;
        else if (omisiones.isEmpty()) estado = anterior.estado() == EstadoPlan.CONFIRMADO ? EstadoPlan.CONFIRMADO : EstadoPlan.VALIDO;
        else estado = anterior.estado();

        return new PlanDeRuteo(anterior.version() + 1, anterior.fecha(), estado, anterior.depositos(), rutas,
                omisiones, advertencias, distancia, duracion, sumarFuentes(anterior, fuentes));
    }

    /** Proveedores del plan anterior más los del recálculo, sin repetir. */
    private static List<FuenteTiempos> sumarFuentes(PlanDeRuteo anterior, List<FuenteTiempos> agregadas) {
        List<FuenteTiempos> todas = new ArrayList<>(anterior.fuentes());
        for (FuenteTiempos f : agregadas) {
            int i = 0;
            while (i < todas.size() && !(todas.get(i).proveedor().equals(f.proveedor())
                    && todas.get(i).multiplicador() == f.multiplicador())) i++;
            if (i == todas.size()) todas.add(f);
            else todas.set(i, new FuenteTiempos(f.proveedor(), f.multiplicador(), todas.get(i).pares() + f.pares()));
        }
        return todas;
    }

    /**
     * Reemplaza las paradas de una ruta por las recalculadas; la ruta pasa a ser el tramo restante.
     * El viaje en curso conserva su hora de salida; un viaje siguiente toma la recalculada.
     */
    private static RutaVehiculo fusionarRuta(RutaVehiculo vieja, RutaVehiculo nueva, boolean enCurso,
                                             Coordenada posicion) {
        Map<String, EstadoParada> estadoPrevio = new HashMap<>();
        for (Parada p : vieja.paradas()) {
            if (p.entrega() != null) estadoPrevio.put(p.entrega().id(), p.estado());
        }

        List<Parada> paradas = new ArrayList<>();
        // Las paradas ya cerradas se conservan como registro: el plan sigue mostrando lo entregado
        // y lo cancelado, y solo se reordena lo que queda por hacer.
        for (Parada p : vieja.paradas()) {
            if (p.entrega() != null
                    && (p.estado() == EstadoParada.ENTREGADO || p.estado() == EstadoParada.CANCELADO)) {
                paradas.add(p.conOrdenYEstado(paradas.size() + 1, p.estado()));
            }
        }

        boolean primera = true;
        for (Parada p : nueva.paradas()) {
            // La primera parada conserva en_camino si ya lo tenía; el resto vuelve a pendiente.
            boolean seguiaEnCamino = primera && p.entrega() != null
                    && estadoPrevio.get(p.entrega().id()) == EstadoParada.EN_CAMINO;
            primera = false;
            paradas.add(p.conOrdenYEstado(paradas.size() + 1,
                    seguiaEnCamino ? EstadoParada.EN_CAMINO : EstadoParada.PENDIENTE));
        }

        if (!enCurso) {
            return new RutaVehiculo(vieja.vehiculo(), vieja.origen(), posicion, nueva.destino(),
                    nueva.salida(), nueva.regreso(), paradas, nueva.distanciaRegresoM(), nueva.duracionRegresoSeg(),
                    nueva.polilineaRegreso(), nueva.polilinea(), nueva.distanciaTotalM(), nueva.duracionTotalSeg());
        }
        // El viaje en curso conserva su salida: los totales deben cubrir la jornada completa y no
        // solo el tramo recalculado desde "ahora", o la duracion no coincide con salida y regreso.
        double recorrido = 0;
        for (Parada p : paradas) {
            if (p.estado() == EstadoParada.ENTREGADO || p.estado() == EstadoParada.CANCELADO) {
                recorrido += p.distanciaDesdeAnteriorM();
            }
        }
        long duracion = Math.max(0, Duration.between(vieja.salida(), nueva.regreso()).getSeconds());
        return new RutaVehiculo(vieja.vehiculo(), vieja.origen(), posicion, nueva.destino(),
                vieja.salida(), nueva.regreso(), paradas, nueva.distanciaRegresoM(), nueva.duracionRegresoSeg(),
                nueva.polilineaRegreso(), nueva.polilinea(), recorrido + nueva.distanciaTotalM(), duracion);
    }
}