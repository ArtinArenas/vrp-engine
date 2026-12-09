package vrp.engine.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vrp.engine.model.ContextoOperativo;
import vrp.engine.model.Entrega;
import vrp.engine.testsupport.Problemas;

class XmlProblemReaderTest {

    @TempDir
    Path temp;

    private static ContextoOperativo contexto() {
        return new ContextoOperativo(LocalDate.of(2026, 10, 26),
                List.of(Problemas.deposito("D1", -34.6, -58.5)),
                List.of(Problemas.vehiculo("V1", 20)));
    }

    @Test
    void leeUnXmlAnidado() throws IOException {
        Path archivo = temp.resolve("clientes.xml");
        Files.writeString(archivo, """
                <entregas>
                  <entrega>
                    <id>E1</id>
                    <nombre>Juan Perez</nombre>
                    <lat>-34.6412</lat>
                    <lon>-58.5923</lon>
                    <demanda>2</demanda>
                    <servicio_min>10</servicio_min>
                  </entrega>
                  <entrega>
                    <id>E2</id>
                    <lat>-34.6521</lat>
                    <lon>-58.5812</lon>
                  </entrega>
                </entregas>
                """);

        ResultadoLectura lectura = new XmlProblemReader().leer(archivo, contexto());

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(2, lectura.problema().entregas().size());
        Entrega e1 = lectura.problema().entregas().get(0);
        assertEquals("E1", e1.id());
        assertEquals("Juan Perez", e1.nombre());
        assertEquals(2, e1.demanda());
        assertEquals(10, e1.servicioMin());
    }

    @Test
    void ignoraElementosConMenosDeDosCampos() throws IOException {
        Path archivo = temp.resolve("plano.xml");
        Files.writeString(archivo, """
                <datos>
                  <version>1</version>
                  <registro><id>E1</id><lat>-34.6</lat><lon>-58.5</lon></registro>
                </datos>
                """);

        ResultadoLectura lectura = new XmlProblemReader().leer(archivo, contexto());

        assertTrue(lectura.valido(), () -> "errores: " + lectura.errores());
        assertEquals(1, lectura.problema().entregas().size());
    }

    @Test
    void unXmlInvalidoEsUnErrorDeLectura() throws IOException {
        Path archivo = temp.resolve("roto.xml");
        Files.writeString(archivo, "<entregas><entrega></entregas>");
        assertThrows(IOException.class, () -> new XmlProblemReader().leer(archivo, contexto()));
    }

    @Test
    void bloqueaLosDoctypeConEntidadesExternas() throws IOException {
        Path archivo = temp.resolve("xxe.xml");
        Files.writeString(archivo, """
                <?xml version="1.0"?>
                <!DOCTYPE datos [ <!ENTITY xxe SYSTEM "file:///c:/windows/win.ini"> ]>
                <entregas><entrega><id>&xxe;</id><lat>-34.6</lat><lon>-58.5</lon></entrega></entregas>
                """);
        assertThrows(IOException.class, () -> new XmlProblemReader().leer(archivo, contexto()));
    }

    @Test
    void sinContextoNoSePuedeLeer() throws IOException {
        Path archivo = temp.resolve("sin-contexto.xml");
        Files.writeString(archivo, "<entregas><e><id>E1</id><lat>-34.6</lat><lon>-58.5</lon></e></entregas>");
        ResultadoLectura lectura = new XmlProblemReader().leer(archivo, null);
        assertNull(lectura.problema());
        assertTrue(lectura.errores().get(0).mensaje().contains("contexto operativo"));
    }

    @Test
    void reconoceLaExtension() {
        assertTrue(new XmlProblemReader().soporta(Path.of("a.XML")));
        assertFalse(new XmlProblemReader().soporta(Path.of("a.xlsx")));
    }
}
