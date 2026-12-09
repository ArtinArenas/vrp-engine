package vrp.engine.io;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ProblemReaderFactoryTest {

    @Test
    void eligeElLectorPorExtension() {
        assertInstanceOf(JsonProblemReader.class, ProblemReaderFactory.para(Path.of("p.json")));
        assertInstanceOf(CsvProblemReader.class, ProblemReaderFactory.para(Path.of("p.CSV")));
        assertInstanceOf(ExcelProblemReader.class, ProblemReaderFactory.para(Path.of("p.xlsx")));
        assertInstanceOf(ExcelProblemReader.class, ProblemReaderFactory.para(Path.of("p.XLS")));
        assertInstanceOf(XmlProblemReader.class, ProblemReaderFactory.para(Path.of("p.xml")));
    }

    @Test
    void unFormatoDesconocidoFalla() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> ProblemReaderFactory.para(Path.of("datos.txt")));
        assertTrue(error.getMessage().contains("Formato no soportado"));
    }
}
