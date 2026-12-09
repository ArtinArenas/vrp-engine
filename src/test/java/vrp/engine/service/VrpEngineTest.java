package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vrp.engine.config.ConfiguracionMotor;
import vrp.engine.io.ResultadoLectura;
import vrp.engine.model.ContextoOperativo;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.resultado.ResultadoFase2;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizUniforme;
import vrp.engine.testsupport.Planes;
import vrp.engine.testsupport.Problemas;
import vrp.engine.testsupport.SolverPorDefecto;

class VrpEngineTest {

    @TempDir
    Path temp;

    private static final Deposito D1 = Problemas.deposito("D1", -34.60, -58.50);
    private static final Entrega E1 = Problemas.entrega("E1", -34.61, -58.51);
    private static final Entrega E2 = Problemas.entrega("E2", -34.62, -58.52);
    private static final Vehiculo V1 = Problemas.vehiculo("V1", 10);

    private static VrpEngine motor() {
        Planificador planificador = new Planificador(MatrizUniforme.de(1_000, 600),
                GeometriaFija.correcta(), SolverPorDefecto.todos(), ParametrosSolver.porDefecto());
        return VrpEngine.crear(planificador);
    }

    private static ProblemaVRP problema(Entrega... entregas) {
        return Problemas.problema(D1, List.of(entregas), V1);
    }

    @Test
    void sinUrlsConfiguradasElMotorNoSePuedeCrear() {
        ConfiguracionMotor cfg = new ConfiguracionMotor(null, null, "auto", 50, 30,
                Objetivo.DISTANCIA, 10, 1_000_000L, 0L, true);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> VrpEngine.crear(cfg));
        assertTrue(error.getMessage().contains("Valhalla.url"));
    }

    @Test
    void planificaAPartirDeUnProblemaGeocodificado() {
        ResultadoFase2 resultado = motor().planificar(problema(E1, E2), true);

        PlanDeRuteo plan = assertInstanceOf(PlanGenerado.class, resultado).plan();
        assertEquals(1, plan.rutas().size());
        assertEquals(2, plan.rutas().get(0).paradas().size());
        assertEquals(LocalDate.of(2026, 10, 26), plan.fecha());
    }

    @Test
    void calculaLaMatrizConElProveedorInyectado() {
        var matriz = motor().calcularMatriz(List.of(Problemas.c(-34.6, -58.5), Problemas.c(-34.61, -58.51)));

        assertEquals(2, matriz.tamano());
        assertEquals(1_000, matriz.distanciasM()[0][1]);
        assertEquals(600, matriz.tiemposSeg()[0][1]);
    }

    @Test
    void obtieneLaGeometriaEntreDosPuntos() {
        String geometria = motor().obtenerGeometria(Problemas.c(-34.6, -58.5), Problemas.c(-34.61, -58.51));
        assertNotNull(geometria);
        assertEquals("", geometria);
    }

    @Test
    void leeJsonDesdeTexto() {
        ResultadoLectura lectura = motor().leerJson("""
                { "fecha": "2026-10-26",
                  "depositos": [ { "id": "D1", "coordenada": { "lat": -34.6, "lon": -58.5 } } ],
                  "vehiculos": [ { "id": "V1", "capacidad": 10, "horaSalida": "08:00" } ],
                  "entregas": [] }
                """, null);

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(1, lectura.problema().vehiculos().size());
    }

    @Test
    void unJsonInvalidoSeInformaSinExcepcion() {
        ResultadoLectura lectura = motor().leerJson("{ roto", null);
        assertFalse(lectura.valido());
        assertEquals("json", lectura.errores().get(0).referencia());
    }

    @Test
    void leeUnArchivoCsvConContexto() throws Exception {
        Path archivo = temp.resolve("clientes.csv");
        Files.writeString(archivo, "id;lat;lon\nE1;-34.61;-58.51\n");
        ContextoOperativo contexto = VrpEngine.contextoDefecto(LocalDate.of(2026, 10, 26),
                List.of(D1), List.of(V1));

        ResultadoLectura lectura = motor().leerArchivo(archivo, contexto);

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(1, lectura.problema().entregas().size());
        assertEquals("E1", lectura.problema().entregas().get(0).id());
    }

    @Test
    void unPlanSobreviveLaCodificacionYDecodificacion() {
        VrpEngine motor = motor();
        PlanDeRuteo plan = ((PlanGenerado) motor.planificar(problema(E1), true)).plan();

        String json = motor.codificarPlan(plan);
        PlanDeRuteo copia = motor.decodificarPlan(json);

        assertEquals(plan, copia);
    }

    @Test
    void unPlanInvalidoNoSePuedeDecodificar() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> motor().decodificarPlan("{ no es un plan"));
        assertTrue(error.getMessage().contains("JSON de plan"));
    }

    @Test
    void confirmaUnPlanDelegandoEnElPlanificador() {
        VrpEngine motor = motor();
        PlanDeRuteo plan = ((PlanGenerado) motor.planificar(problema(E1), true)).plan();

        assertSame(plan, motor.confirmar(plan, Set.of()));
    }

    @Test
    void reoptimizarSinCambiosDevuelveElMismoPlan() {
        VrpEngine motor = motor();
        PlanDeRuteo plan = ((PlanGenerado) motor.planificar(problema(E1, E2), true)).plan();
        CambiosJornada cambios = new CambiosJornada(Planes.aLas(9, 0), List.of(), List.of(),
                List.of(), List.of());

        PlanDeRuteo nuevo = assertInstanceOf(PlanGenerado.class,
                motor.reoptimizar(plan, cambios)).plan();

        assertSame(plan, nuevo);
    }

    @Test
    void lasFabricasCreanModelosValidos() {
        ContextoOperativo contexto = VrpEngine.contextoDefecto(LocalDate.of(2026, 10, 26),
                List.of(D1), List.of(V1));
        assertEquals(LocalDate.of(2026, 10, 26), contexto.fecha());
        assertEquals(1, contexto.depositos().size());

        Entrega entrega = VrpEngine.entrega("E9", "Cliente", Problemas.c(-34.6, -58.5),
                2, 10, null, 3);
        assertEquals("E9", entrega.id());
        assertEquals(3, entrega.prioridad());

        Vehiculo vehiculo = VrpEngine.vehiculo("V9", "Camion", 15, LocalTime.of(7, 0),
                LocalTime.of(19, 0), "D1", "D1", 2);
        assertEquals(2, vehiculo.maxViajes());

        Deposito deposito = VrpEngine.deposito("D9", "Base", Problemas.c(-34.6, -58.5),
                LocalTime.of(6, 0), LocalTime.of(22, 0), 15);
        assertEquals(15, deposito.estadiaMin());
    }

    @Test
    void exponeSusComponentes() {
        VrpEngine motor = motor();
        assertNotNull(motor.planificador());
        assertNotNull(motor.reoptimizador());
        assertNotNull(motor.planificador().matriz());
        assertNotNull(motor.planificador().geometria());
    }
}
