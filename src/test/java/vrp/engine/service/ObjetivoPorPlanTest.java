package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.plan.PlanDeRuteo;
import vrp.engine.plan.RutaVehiculo;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.routing.FuenteTiempos;
import vrp.engine.routing.MatrizRuteo;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.OrToolsVrpSolver;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizFija;
import vrp.engine.testsupport.Problemas;

/** El objetivo se elige por plan y cambia las rutas. */
class ObjetivoPorPlanTest {

    private static final ParametrosSolver BASE = ParametrosSolver.porDefecto().conTiempoLimiteSeg(3);

    private static VrpEngine motor(MatrizRuteo matriz) {
        return VrpEngine.crear(new Planificador(MatrizFija.de(matriz), GeometriaFija.correcta(),
                new OrToolsVrpSolver(), BASE));
    }

    private static PlanDeRuteo planificar(VrpEngine motor, ProblemaVRP problema, ParametrosSolver parametros) {
        return ((PlanGenerado) motor.planificar(problema, Map.of(), 0, 1, parametros)).plan();
    }

    /** D-A-B-D es corto y lento; D-B-A-D, largo y rapido. */
    @Test
    void menosKilometrosYMenosTiempoDanRecorridosDistintos() {
        MatrizRuteo matriz = new MatrizRuteo(
                new double[][]{{0, 1000, 5000}, {5000, 0, 1000}, {1000, 5000, 0}},
                new long[][]{{0, 3000, 300}, {300, 0, 3000}, {3000, 300, 0}},
                List.of(new FuenteTiempos("valhalla", 1.2, 6)));
        ProblemaVRP problema = Problemas.problema(Problemas.deposito("D", -34.60, -58.50),
                List.of(Problemas.entrega("A", -34.61, -58.51), Problemas.entrega("B", -34.62, -58.52)),
                Problemas.vehiculo("V", 10));
        VrpEngine motor = motor(matriz);

        PlanDeRuteo km = planificar(motor, problema, motor.parametros().conObjetivo(Objetivo.DISTANCIA));
        PlanDeRuteo tiempo = planificar(motor, problema, motor.parametros().conObjetivo(Objetivo.TIEMPO));

        assertEquals("A", km.rutas().get(0).paradas().get(0).entrega().id());
        assertEquals("B", tiempo.rutas().get(0).paradas().get(0).entrega().id());
        assertEquals(List.of(new FuenteTiempos("valhalla", 1.2, 6)), km.fuentes());
        assertEquals(km.fuentes(), motor.decodificarPlan(motor.codificarPlan(km)).fuentes(), "se guarda con el plan");
    }

    @Test
    void elBalanceoReparteEntreLosVehiculosSinDejarEntregasAfuera() {
        int n = 13;
        double[][] d = new double[n][n];
        long[][] t = new long[n][n];
        List<Entrega> entregas = new ArrayList<>();
        // Todas en fila, saliendo del deposito: para menos km conviene un solo vehiculo.
        for (int i = 0; i < n; i++) {
            if (i > 0) entregas.add(Problemas.entrega("E" + i, -34.60 - i * 0.02, -58.50));
            for (int j = 0; j < n; j++) {
                d[i][j] = Math.abs(i - j) * 2_000;
                t[i][j] = Math.abs(i - j) * 200;
            }
        }
        ProblemaVRP problema = Problemas.problema(Problemas.deposito("D", -34.60, -58.50), entregas,
                Problemas.vehiculo("V1", 100), Problemas.vehiculo("V2", 100));
        // Un extremo a cada lado del deposito: se separan en dos grupos.
        for (int i = 7; i < n; i++) {
            for (int j = 1; j < 7; j++) {
                d[i][j] = d[j][i] = ((i - 6) + j) * 2_000;
                t[i][j] = t[j][i] = ((i - 6) + j) * 200;
            }
            d[0][i] = d[i][0] = (i - 6) * 2_000;
            t[0][i] = t[i][0] = (i - 6) * 200;
        }
        VrpEngine motor = motor(new MatrizRuteo(d, t));

        PlanDeRuteo km = planificar(motor, problema, BASE);
        PlanDeRuteo parejo = planificar(motor, problema, BASE.conCoeficienteBalanceo(10));

        assertEquals(1, conParadas(km), "con menos km alcanza un vehiculo");
        assertEquals(2, conParadas(parejo));
        assertTrue(parejo.omisiones().isEmpty());
        assertEquals(6, parejo.rutas().get(0).paradas().size());
        assertEquals(6, parejo.rutas().get(1).paradas().size());
    }

    private static long conParadas(PlanDeRuteo plan) {
        return plan.rutas().stream().map(RutaVehiculo::paradas).filter(p -> !p.isEmpty()).count();
    }
}
