package vrp.engine.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import vrp.engine.model.Coordenada;

class Polyline6Test {

    @Test
    void codificaYDECodificaLaMismaLista() {
        List<Coordenada> original = List.of(
                new Coordenada(-34.641234, -58.592345),
                new Coordenada(-34.650000, -58.580001),
                new Coordenada(-34.660000, -58.570000));
        assertEquals(original, Polyline6.decodificar(Polyline6.codificar(original)));
    }

    @Test
    void unaListaVaciaSeCodificaComoTextoVacio() {
        assertEquals("", Polyline6.codificar(List.of()));
        assertTrue(Polyline6.decodificar("").isEmpty());
        assertTrue(Polyline6.decodificar(null).isEmpty());
    }

    @Test
    void codificaConPrecisionDeSeisDecimales() {
        Coordenada punto = new Coordenada(-34.6412345, -58.5923456);
        String texto = Polyline6.codificar(List.of(punto));
        Coordenada decodificada = Polyline6.decodificar(texto).get(0);
        assertEquals(-34.641234, decodificada.lat(), 1e-6, "Math.round redondea -34.6412345 hacia arriba");
        assertEquals(-58.592346, decodificada.lon(), 1e-6);
    }

    @Test
    void codificaUnPuntoConocido() {
        // (0,0) seguido de (0.000001, 0.000001): dos incrementos unitarios en zigzag.
        String texto = Polyline6.codificar(List.of(
                new Coordenada(0, 0), new Coordenada(0.000001, 0.000001)));
        assertEquals("??AA", texto);
        assertEquals(List.of(new Coordenada(0, 0), new Coordenada(0.000001, 0.000001)),
                Polyline6.decodificar(texto));
    }

    @Test
    void unaPolilineaTruncadaFallaConUnMensajeClaro() {
        String valida = Polyline6.codificar(List.of(new Coordenada(-34.6, -58.5)));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> Polyline6.decodificar(valida.substring(0, 1)));
        assertTrue(error.getMessage().contains("Polilinea invalida"));
    }

    @Test
    void unCaracterFueraDeRangoFalla() {
        assertThrows(IllegalArgumentException.class, () -> Polyline6.decodificar(" "));
    }

    @Test
    void codificaVariosPuntosSinSeparadores() {
        String texto = Polyline6.codificar(List.of(
                new Coordenada(-34.6, -58.5), new Coordenada(-34.7, -58.6)));
        assertTrue(texto.length() > 4);
        assertEquals(2, Polyline6.decodificar(texto).size());
    }
}
