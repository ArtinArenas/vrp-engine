package vrp.engine.routing;

import java.io.IOException;

/**
 * El servicio funciona pero no acepta este bloque (por ejemplo, puntos demasiado lejanos o sin calles
 * cerca). A diferencia de otros errores, el resto de la matriz se puede seguir pidiendo.
 */
public class BloqueRechazadoException extends IOException {

    public BloqueRechazadoException(String mensaje) {
        super(mensaje);
    }
}
