package cliente;

import com.github.sarxos.webcam.Webcam;
import com.github.sarxos.webcam.WebcamPanel;
import javax.swing.JFrame;

public class PruebaCamara {
    public static void main(String[] args) {
        // Detectar la cámara predeterminada
        Webcam webcam = Webcam.getDefault();
        
        if (webcam != null) {
            System.out.println("Webcam detectada: " + webcam.getName());
            
            // Crear un panel de visualización
            WebcamPanel panel = new WebcamPanel(webcam);
            panel.setFPSDisplayed(true);
            panel.setImageSizeDisplayed(true);
            panel.setMirrored(true);

            // Ventana de prueba
            JFrame ventana = new JFrame("Prueba de Cámara");
            ventana.add(panel);
            ventana.pack();
            ventana.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            ventana.setVisible(true);
        } else {
            System.out.println("No se encontró ninguna cámara.");
        }
    }
}