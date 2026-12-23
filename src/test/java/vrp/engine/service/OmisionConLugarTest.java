package vrp.engine.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Entrega;
import vrp.engine.model.Vehiculo;
import vrp.engine.plan.MotivoOmision;
import vrp.engine.plan.Omision;
import vrp.engine.resultado.PlanGenerado;
import vrp.engine.solver.Objetivo;
import vrp.engine.solver.ParametrosSolver;
import vrp.engine.solver.RutaNodos;
import vrp.engine.solver.SolucionVrp;
import vrp.engine.solver.VrpSolver;
import vrp.engine.testsupport.GeometriaFija;
import vrp.engine.testsupport.MatrizUniforme;
import vrp.engine.testsupport.Problemas;

/** Una omisión por falta de tiempo de cálculo no se informa como si no hubiera lugar. */
class OmisionConLugarTest {

    private static Entrega entrega(String id, int demanda) {
        return new Entrega(id, id, Problemas.c(-34.61, -58.51), demanda, 5, null, 1, Set.of(), 0, 0);
    }

    /** Planifica con un solver que se quedó sin tiempo: ubicó la primera entrega y omitió la segunda. */
    private static MotivoOmision motivoDeLaSegunda(int capacidad) {
        VrpSolver cortado = (modelo, matriz, parametros) -> {
            int primero = modelo.primerNodoEntrega();
            return new SolucionVrp(List.of(new RutaNodos(0, List.of(primero))), List.of(primero + 1), false);
        };
        Planificador planificador = new Planificador(MatrizUniforme.de(1_000, 600), GeometriaFija.correcta(), cortado,
                new ParametrosSolver(Objetivo.DISTANCIA, 2, 10_000_000L, 0L, true));
        Vehiculo camion = new Vehiculo("V1", "V1", capacidad, LocalTime.of(8, 0), LocalTime.of(18, 0), null, null, 1,
                Set.of(), null, null, null);
        var plan = ((PlanGenerado) planificador.planificar(Problemas.problema(
                Problemas.deposito("D1", -34.60, -58.50), List.of(entrega("A", 4), entrega("B", 4)), camion),
                Map.of(), null, 1)).plan();
        return plan.omisiones().stream().map(Omision::motivo).findFirst().orElseThrow();
    }

    @Test
    void siHabiaLugarElMotivoEsElTiempo() {
        assertEquals(MotivoOmision.TIEMPO_INSUFICIENTE, motivoDeLaSegunda(10));
    }

    @Test
    void siElCamionEstaLlenoSonLasRestricciones() {
        assertEquals(MotivoOmision.RESTRICCIONES_COMBINADAS, motivoDeLaSegunda(5));
    }
}
