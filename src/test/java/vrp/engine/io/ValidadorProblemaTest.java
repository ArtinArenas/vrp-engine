package vrp.engine.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Deposito;
import vrp.engine.model.Entrega;
import vrp.engine.model.ProblemaVRP;
import vrp.engine.model.Vehiculo;
import vrp.engine.model.VentanaHoraria;
import vrp.engine.resultado.ErrorLectura;
import vrp.engine.testsupport.Problemas;

class ValidadorProblemaTest {

    private static final Deposito D1 = Problemas.deposito("D1", -34.6, -58.5);
    private static final Entrega E1 = Problemas.entrega("E1", -34.61, -58.51);

    private static List<ErrorLectura> validar(ProblemaVRP p) {
        return ValidadorProblema.validar(p);
    }

    private static void contiene(List<ErrorLectura> errores, String fragmento) {
        assertTrue(errores.stream().anyMatch(e -> e.mensaje().contains(fragmento)),
                () -> "Se esperaba un error con '" + fragmento + "' en " + errores);
    }

    @Test
    void unProblemaCompletoNoTieneErrores() {
        assertTrue(validar(Problemas.problema(D1, List.of(E1), Problemas.vehiculo("V1", 10))).isEmpty());
    }

    @Test
    void faltaLaFecha() {
        ProblemaVRP p = new ProblemaVRP(null, List.of(D1), List.of(E1), List.of(Problemas.vehiculo("V1", 10)));
        contiene(validar(p), "Falta la fecha");
    }

    @Test
    void hacenFaltaDepositoYVehiculo() {
        ProblemaVRP p = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(), List.of(E1), List.of());
        List<ErrorLectura> errores = validar(p);
        contiene(errores, "al menos un deposito");
        contiene(errores, "al menos un vehiculo");
    }

    @Test
    void losIdsDeDepositoYEntregaSonUnicosEntreSi() {
        ProblemaVRP p = Problemas.problema(D1, List.of(Problemas.entrega("D1", -34.61, -58.51)),
                Problemas.vehiculo("V1", 10));
        contiene(validar(p), "Id duplicado");
    }

    @Test
    void elDepositoSinIdEsUnError() {
        Deposito sinId = new Deposito(" ", null, Problemas.c(-34.6, -58.5), null, null, 0);
        ProblemaVRP p = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(sinId), List.of(E1),
                List.of(Problemas.vehiculo("V1", 10)));
        contiene(validar(p), "Deposito sin id");
    }

    @Test
    void laEntregaSinIdEsUnError() {
        Entrega sinId = new Entrega(null, null, Problemas.c(-34.61, -58.51), 0, 0, null, 1);
        ProblemaVRP p = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1), List.of(sinId),
                List.of(Problemas.vehiculo("V1", 10)));
        contiene(validar(p), "Entrega sin id");
    }

    @Test
    void laDemandaYServicioNegativosSonErrores() {
        Entrega e = new Entrega("E1", null, Problemas.c(-34.61, -58.51), -1, -2, null, 1);
        List<ErrorLectura> errores = validar(Problemas.problema(D1, List.of(e), Problemas.vehiculo("V1", 10)));
        contiene(errores, "demanda no puede ser negativa");
        contiene(errores, "tiempo de servicio no puede ser negativo");
    }

    @Test
    void laVentanaQueCruzaLaMedianocheEsValida() {
        Entrega e = new Entrega("E1", null, Problemas.c(-34.61, -58.51), 1, 0,
                new VentanaHoraria(LocalTime.of(22, 0), LocalTime.of(2, 0)), 1);
        org.junit.jupiter.api.Assertions.assertTrue(
                validar(Problemas.problema(D1, List.of(e), Problemas.vehiculo("V1", 10))).isEmpty());
    }

    @Test
    void laVentanaSinDuracionEsUnError() {
        Entrega e = new Entrega("E1", null, Problemas.c(-34.61, -58.51), 1, 0,
                new VentanaHoraria(LocalTime.of(9, 0), LocalTime.of(9, 0)), 1);
        contiene(validar(Problemas.problema(D1, List.of(e), Problemas.vehiculo("V1", 10))),
                "empieza y termina a la misma hora");
    }

    @Test
    void laVentanaIncompletaEsUnError() {
        Entrega e = new Entrega("E1", null, Problemas.c(-34.61, -58.51), 1, 0,
                new VentanaHoraria(LocalTime.of(9, 0), null), 1);
        contiene(validar(Problemas.problema(D1, List.of(e), Problemas.vehiculo("V1", 10))),
                "requiere desde y hasta");
    }

    @Test
    void elVehiculoSinIdEsUnError() {
        Vehiculo v = new Vehiculo(" ", null, 10, LocalTime.of(8, 0), null, null, null, 1);
        contiene(validar(Problemas.problema(D1, List.of(E1), v)), "Vehiculo sin id");
    }

    @Test
    void losIdsDeVehiculoSonUnicos() {
        ProblemaVRP p = Problemas.problema(D1, List.of(E1),
                Problemas.vehiculo("V1", 10), Problemas.vehiculo("V1", 20));
        contiene(validar(p), "Id de vehiculo duplicado");
    }

    @Test
    void laCapacidadNegativaEsUnError() {
        contiene(validar(Problemas.problema(D1, List.of(E1), Problemas.vehiculo("V1", -1))),
                "capacidad no puede ser negativa");
    }

    @Test
    void faltaLaHoraDeSalida() {
        Vehiculo v = new Vehiculo("V1", null, 10, null, null, null, null, 1);
        contiene(validar(Problemas.problema(D1, List.of(E1), v)), "Falta la hora de salida");
    }

    @Test
    void laHoraDeFinNoPuedeSerIgualALaDeSalida() {
        Vehiculo v = new Vehiculo("V1", null, 10, LocalTime.of(8, 0), LocalTime.of(8, 0), null, null, 1);
        contiene(validar(Problemas.problema(D1, List.of(E1), v)), "no puede ser igual a la de salida");
    }

    @Test
    void laJornadaQueTerminaAlDiaSiguienteEsValida() {
        Vehiculo v = new Vehiculo("V1", null, 10, LocalTime.of(20, 0), LocalTime.of(4, 0), null, null, 1);
        org.junit.jupiter.api.Assertions.assertTrue(validar(Problemas.problema(D1, List.of(E1), v)).isEmpty());
    }

    @Test
    void conVariosDepositosHayQueIndicarElDeSalida() {
        Deposito d2 = Problemas.deposito("D2", -34.7, -58.6);
        ProblemaVRP p = new ProblemaVRP(LocalDate.of(2026, 10, 26), List.of(D1, d2), List.of(E1),
                List.of(Problemas.vehiculo("V1", 10)));
        contiene(validar(p), "Falta el deposito de salida");
    }

    @Test
    void unDepositoReferenciadoInexistenteEsUnError() {
        Vehiculo v = new Vehiculo("V1", null, 10, LocalTime.of(8, 0), null, "NO", "TAMPOCO", 1);
        List<ErrorLectura> errores = validar(Problemas.problema(D1, List.of(E1), v));
        contiene(errores, "Deposito de salida inexistente");
        contiene(errores, "Deposito de llegada inexistente");
    }

    @Test
    void variosErroresSeInformanJuntos() {
        Vehiculo v = new Vehiculo("V1", null, -5, null, null, null, null, 1);
        Entrega e = new Entrega("E1", null, Problemas.c(-34.61, -58.51), -2, -1, null, 1);
        ProblemaVRP p = new ProblemaVRP(null, List.of(D1), List.of(e), List.of(v));
        assertEquals(5, validar(p).size());
    }
}
