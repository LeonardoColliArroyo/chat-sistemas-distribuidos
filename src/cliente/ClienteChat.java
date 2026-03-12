package cliente;

import com.github.sarxos.webcam.Webcam;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.util.Enumeration;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.sound.sampled.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.*;

/**
 * ClienteChat v5
 *
 * CORRECCIONES EN ESTA VERSION:
 *
 * 1. PREFIJO DE IP EN CADA FRAME:
 *    Cada paquete de video lleva los primeros 4 bytes como la IP del remitente
 *    original (ej. 25.1.x.x). El servidor reenvía el paquete completo sin
 *    modificarlo. El receptor lee esos 4 bytes para saber de quién viene el
 *    frame, en lugar de usar la IP del paquete UDP (que sería la IP del servidor).
 *    Esto resuelve el problema de que el receptor descartaba todos los frames
 *    pensando que eran su propio eco.
 *
 * 2. COMPRESIÓN JPG CONTROLADA:
 *    Se usa ImageWriter con calidad 0.35 (35%) en lugar de ImageIO.write().
 *    Frames de 160x120 a 35% pesan ~3-6KB, fluidos en Hamachi (~10fps efectivos).
 *
 * 3. CÁMARA NO SE ABRE SOLA:
 *    La cámara solo se abre cuando el usuario hace clic en ON.
 *    El constructor ya no llama a iniciarTransmisionVideo().
 */
public class ClienteChat extends JFrame {

    private static final int PUERTO_CHAT      = 12345;
    private static final int PUERTO_VIDEO_SRV = 5000;
    private static final int PUERTO_AUDIO_SRV = 6000;

    // Tamaño del prefijo: 4 bytes de IP + 1 byte separador = 5 bytes
    // Formato: [b0][b1][b2][b3][0xFF] + datos JPG
    private static final int PREFIX_LEN = 5;

    // UI
    private JTextPane    areaChat;
    private JTextField   campoMensaje;
    private JPanel       contenedorVideos, panelDerecho, panelInferior,
                         panelControlesVideo, panelSuperior;
    private JButton      btnAbrirEmojis, btnModo, btnCamara, btnMicro, btnEnviar, btnSalir;
    private JProgressBar barraAudio;
    private ConcurrentHashMap<String, JLabel> participantes = new ConcurrentHashMap<>();

    // Red
    private PrintWriter    salidaTexto;
    private Socket         socketTCP;
    private DatagramSocket socketVideoEnvio;
    private DatagramSocket socketVideoRecep;
    private DatagramSocket socketAudioEnvio;
    private DatagramSocket socketAudioRecep;

    // Estado
    private String  IP_SERVIDOR;
    private String  nombreUsuario;
    private boolean camaraActiva = false, microActivo = false, modoOscuro = true;
    private String  miIP;
    private byte[]  miIPBytes; // los 4 bytes de mi IP para el prefijo
    private Webcam  webcam;

    // Colores
    private Color COLOR_FONDO, COLOR_PANEL, COLOR_TEXTO, COLOR_ACCENTO, COLOR_INPUT;

    // =========================================================================

    public ClienteChat() {
        IP_SERVIDOR   = pedirInput("IP del Servidor (Hamachi):", "25.x.x.x");
        nombreUsuario = pedirInput("Tu Nombre:", "Usuario");

        if (IP_SERVIDOR == null || IP_SERVIDOR.isBlank() ||
            nombreUsuario == null || nombreUsuario.isBlank()) {
            JOptionPane.showMessageDialog(null, "Datos incompletos. Cerrando.");
            System.exit(0);
        }

        miIP      = detectarIPVPN();
        miIPBytes = ipABytes(miIP);
        System.out.println("[INFO] Mi IP Hamachi : " + miIP);
        System.out.println("[INFO] IP Servidor   : " + IP_SERVIDOR);

        construirUI();
        actualizarUI();
        conectarAlChat();
        abrirSocketsUDP();
        iniciarRecepcionVideo();
        iniciarAudio();

        setVisible(true);
    }

    // ── Helpers de inicio ────────────────────────────────────────────────────

    private String pedirInput(String msg, String def) {
        return JOptionPane.showInputDialog(null, msg, def);
    }

    private String detectarIPVPN() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address)) continue;
                    String ip = a.getHostAddress();
                    if (ip.startsWith("25.") || ip.startsWith("10."))
                        return ip;
                }
            }
        } catch (Exception e) { e.printStackTrace(); }
        try { return InetAddress.getLocalHost().getHostAddress(); }
        catch (Exception e) { return "127.0.0.1"; }
    }

    /** Convierte "25.1.209.92" en byte[]{25, 1, -47, 92} */
    private byte[] ipABytes(String ip) {
        try { return InetAddress.getByName(ip).getAddress(); }
        catch (Exception e) { return new byte[]{0,0,0,0}; }
    }

    /** Convierte byte[4] de vuelta a "25.1.209.92" */
    private String bytesAIP(byte[] b) {
        return (b[0] & 0xFF) + "." + (b[1] & 0xFF) + "." + (b[2] & 0xFF) + "." + (b[3] & 0xFF);
    }

    private void abrirSocketsUDP() {
        try {
            socketVideoEnvio = new DatagramSocket();
            socketVideoRecep = new DatagramSocket();
            socketAudioEnvio = new DatagramSocket();
            socketAudioRecep = new DatagramSocket();

            System.out.println("[INFO] Puertos UDP:"
                + "  videoEnvio="  + socketVideoEnvio.getLocalPort()
                + "  videoRecep="  + socketVideoRecep.getLocalPort()
                + "  audioEnvio="  + socketAudioEnvio.getLocalPort()
                + "  audioRecep="  + socketAudioRecep.getLocalPort());

            InetAddress srv = InetAddress.getByName(IP_SERVIDOR);
            byte[] reg = {1};
            socketVideoRecep.send(new DatagramPacket(reg, 1, srv, PUERTO_VIDEO_SRV));
            socketAudioRecep.send(new DatagramPacket(reg, 1, srv, PUERTO_AUDIO_SRV));

            System.out.println("[INFO] Sockets de recepción registrados.");
        } catch (Exception e) {
            System.err.println("[ERROR] Sockets UDP: " + e.getMessage());
            e.printStackTrace();
        }
    }

    // ── Chat TCP ──────────────────────────────────────────────────────────────

    private void conectarAlChat() {
        new Thread(() -> {
            try {
                socketTCP   = new Socket(IP_SERVIDOR, PUERTO_CHAT);
                salidaTexto = new PrintWriter(socketTCP.getOutputStream(), true);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socketTCP.getInputStream()));
                String linea;
                while ((linea = in.readLine()) != null)
                    appendToPane(areaChat, linea + "\n");
            } catch (Exception e) {
                appendToPane(areaChat, "[ERROR] No se pudo conectar al chat.\n");
            }
        }).start();
    }

    private void enviarTexto() {
        String txt = campoMensaje.getText().trim();
        if (salidaTexto != null && !txt.isEmpty()) {
            salidaTexto.println(nombreUsuario + ": " + txt);
            campoMensaje.setText("");
            campoMensaje.requestFocus();
        }
    }

    // ── Video recepción ───────────────────────────────────────────────────────

    private void iniciarRecepcionVideo() {
        new Thread(() -> {
            // Buffer: 5 bytes prefijo + hasta 65502 bytes de JPG
            byte[] buffer = new byte[65507];
            while (true) {
                try {
                    DatagramPacket pkt = new DatagramPacket(buffer, buffer.length);
                    socketVideoRecep.receive(pkt);

                    int len = pkt.getLength();
                    // Paquete válido: debe tener al menos el prefijo + algo de JPG
                    if (len <= PREFIX_LEN) continue;

                    // Leer los 4 bytes del prefijo para saber la IP real del remitente
                    byte[] prefijo = new byte[4];
                    System.arraycopy(pkt.getData(), 0, prefijo, 0, 4);
                    String ipRemitente = bytesAIP(prefijo);

                    // Ignorar si el prefijo dice que somos nosotros
                    if (ipRemitente.equals(miIP)) continue;

                    // Decodificar la imagen (bytes después del prefijo)
                    int imgLen = len - PREFIX_LEN;
                    BufferedImage img = ImageIO.read(
                            new ByteArrayInputStream(pkt.getData(), PREFIX_LEN, imgLen));

                    if (img != null) {
                        final String ip = ipRemitente;
                        SwingUtilities.invokeLater(() -> mostrarFrameRemoto(ip, img));
                    }
                } catch (Exception e) {
                    System.err.println("[VIDEO-RECEP] " + e.getMessage());
                }
            }
        }, "hilo-video-recepcion").start();
    }

    private void mostrarFrameRemoto(String ip, BufferedImage img) {
        if (!participantes.containsKey(ip)) {
            for (int i = 1; i < 4; i++) {
                String key = "espacio_" + i;
                if (participantes.containsKey(key)) {
                    JLabel slot = participantes.remove(key);
                    slot.setText("");
                    slot.setBorder(BorderFactory.createTitledBorder(
                            null, "Nodo: " + ip, 0, 0, null, Color.WHITE));
                    participantes.put(ip, slot);
                    break;
                }
            }
        }
        JLabel remoto = participantes.get(ip);
        if (remoto != null && remoto.getWidth() > 0 && remoto.getHeight() > 0) {
            remoto.setIcon(new ImageIcon(
                    img.getScaledInstance(remoto.getWidth(), remoto.getHeight(), Image.SCALE_FAST)));
            remoto.setText("");
        }
    }

    // ── Video transmisión ─────────────────────────────────────────────────────

    private void iniciarTransmisionVideo() {
        new Thread(() -> {
            try {
                if (webcam == null) {
                    webcam = Webcam.getDefault();
                    if (webcam == null) {
                        SwingUtilities.invokeLater(() ->
                            JOptionPane.showMessageDialog(this,
                                "No se detectó cámara.", "Error", JOptionPane.ERROR_MESSAGE));
                        camaraActiva = false;
                        actualizarUI();
                        return;
                    }
                    // Resolución más baja soportada por la mayoría de webcams
                    webcam.setViewSize(new Dimension(176, 144));
                    webcam.open();
                    System.out.println("[CÁMARA] Abierta.");
                }

                InetAddress srv = InetAddress.getByName(IP_SERVIDOR);

                // Preparar el compresor JPG con calidad controlada
                ImageWriter jpgWriter = ImageIO.getImageWritersByFormatName("jpg").next();
                ImageWriteParam jpgParam = jpgWriter.getDefaultWriteParam();
                jpgParam.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                jpgParam.setCompressionQuality(0.35f); // 35% — buen balance calidad/tamaño

                while (camaraActiva) {
                    BufferedImage frame = webcam.getImage();
                    if (frame == null) { Thread.sleep(50); continue; }

                    // Mostrar localmente
                    SwingUtilities.invokeLater(() -> {
                        JLabel local = participantes.get("local");
                        if (local != null && local.getWidth() > 0) {
                            local.setIcon(new ImageIcon(
                                frame.getScaledInstance(local.getWidth(), local.getHeight(), Image.SCALE_FAST)));
                            local.setText("");
                        }
                    });

                    // Comprimir con calidad controlada
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    jpgWriter.setOutput(new MemoryCacheImageOutputStream(baos));
                    jpgWriter.write(null,
                            new javax.imageio.IIOImage(frame, null, null), jpgParam);
                    byte[] jpgBytes = baos.toByteArray();

                    // Construir paquete: [4 bytes IP][0xFF][datos JPG]
                    byte[] paquete = new byte[PREFIX_LEN + jpgBytes.length];
                    System.arraycopy(miIPBytes, 0, paquete, 0, 4);
                    paquete[4] = (byte) 0xFF; // separador
                    System.arraycopy(jpgBytes, 0, paquete, PREFIX_LEN, jpgBytes.length);

                    if (paquete.length <= 65507)
                        socketVideoEnvio.send(
                                new DatagramPacket(paquete, paquete.length, srv, PUERTO_VIDEO_SRV));

                    Thread.sleep(100); // ~10 fps, más estable en Hamachi
                }

                // Al apagar la cámara
                jpgWriter.dispose();
                SwingUtilities.invokeLater(() -> {
                    JLabel local = participantes.get("local");
                    if (local != null) { local.setIcon(null); local.setText("Cámara Desactivada"); }
                });

            } catch (Exception e) {
                System.err.println("[CÁMARA] " + e.getMessage());
                e.printStackTrace();
            }
        }, "hilo-video-transmision").start();
    }

    // ── Audio ─────────────────────────────────────────────────────────────────

    private void iniciarAudio() {
        AudioFormat format = new AudioFormat(8000.0f, 16, 1, true, false);

        new Thread(() -> {
            try {
                TargetDataLine mic = AudioSystem.getTargetDataLine(format);
                mic.open(format);
                mic.start();
                byte[] buf = new byte[4096];
                InetAddress srv = InetAddress.getByName(IP_SERVIDOR);
                while (true) {
                    int read = mic.read(buf, 0, buf.length);
                    if (microActivo && read > 0) {
                        double sum = 0;
                        for (int i = 0; i < read; i++) sum += buf[i] * buf[i];
                        int nivel = (int) Math.min(100, Math.sqrt(sum / read) * 2);
                        SwingUtilities.invokeLater(() -> barraAudio.setValue(nivel));
                        socketAudioEnvio.send(new DatagramPacket(buf, read, srv, PUERTO_AUDIO_SRV));
                    } else {
                        SwingUtilities.invokeLater(() -> barraAudio.setValue(0));
                    }
                }
            } catch (Exception e) { System.err.println("[AUDIO-MIC] " + e.getMessage()); }
        }, "hilo-audio-captura").start();

        new Thread(() -> {
            try {
                SourceDataLine speakers = AudioSystem.getSourceDataLine(format);
                speakers.open(format);
                speakers.start();
                byte[] buf = new byte[4096];
                while (true) {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    socketAudioRecep.receive(pkt);
                    int len = pkt.getLength();
                    int parLen = len - (len % 2);
                    if (parLen > 0) speakers.write(pkt.getData(), 0, parLen);
                }
            } catch (Exception e) { System.err.println("[AUDIO-SPK] " + e.getMessage()); }
        }, "hilo-audio-recepcion").start();
    }

    // ── Botones ───────────────────────────────────────────────────────────────

    private void alternarCamara() {
        camaraActiva = !camaraActiva;
        btnCamara.setText(camaraActiva ? "📷 ON" : "📷 OFF");
        actualizarUI();
        if (camaraActiva) {
            iniciarTransmisionVideo(); // se abre SOLO cuando el usuario hace clic
        } else {
            if (webcam != null && webcam.isOpen()) { webcam.close(); webcam = null; }
        }
    }

    private void alternarMicro() {
        microActivo = !microActivo;
        btnMicro.setText(microActivo ? "🎤 ON" : "🎤 OFF");
        actualizarUI();
    }

    private void salirDeSala() {
        if (JOptionPane.showConfirmDialog(this, "¿Seguro que quieres salir?", "Salir",
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
            try {
                if (socketTCP        != null) socketTCP.close();
                if (socketVideoEnvio != null) socketVideoEnvio.close();
                if (socketVideoRecep != null) socketVideoRecep.close();
                if (socketAudioEnvio != null) socketAudioEnvio.close();
                if (socketAudioRecep != null) socketAudioRecep.close();
                if (webcam != null && webcam.isOpen()) webcam.close();
            } catch (Exception ignored) {}
            System.exit(0);
        }
    }

    // ── Construcción de la UI ─────────────────────────────────────────────────

    private void construirUI() {
        definirColores();
        setTitle("ConnectV Pro - " + nombreUsuario);
        setSize(1200, 800);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(15, 10));

        panelSuperior = new JPanel(new BorderLayout());
        panelSuperior.setBorder(new EmptyBorder(5, 15, 5, 15));
        btnModo  = new JButton("🌙");
        btnSalir = new JButton("Salir de la Sala");
        btnModo.addActionListener(e  -> alternarTema());
        btnSalir.addActionListener(e -> salirDeSala());
        panelSuperior.add(btnModo, "West");
        panelSuperior.add(new JLabel("ConnectV Pro - Sala Global", JLabel.CENTER), "Center");
        panelSuperior.add(btnSalir, "East");
        add(panelSuperior, "North");

        JPanel wrapperVideo = new JPanel(new BorderLayout(0, 10));
        wrapperVideo.setBorder(new EmptyBorder(0, 15, 15, 0));
        contenedorVideos = new JPanel(new GridLayout(2, 2, 10, 10));
        contenedorVideos.setBackground(Color.BLACK);
        for (int i = 0; i < 4; i++) {
            String txt   = (i == 0) ? "Cámara Desactivada" : "Esperando conexión...";
            String title = (i == 0) ? "Tú" : "Espacio " + i;
            JLabel slot  = new JLabel(txt, JLabel.CENTER);
            slot.setOpaque(true);
            slot.setBackground(Color.BLACK);
            slot.setForeground(Color.WHITE);
            slot.setBorder(BorderFactory.createTitledBorder(null, title, 0, 0, null, Color.WHITE));
            participantes.put((i == 0) ? "local" : "espacio_" + i, slot);
            contenedorVideos.add(slot);
        }

        panelControlesVideo = new JPanel(new FlowLayout(FlowLayout.CENTER, 20, 10));
        btnCamara = new JButton("📷 OFF");
        btnMicro  = new JButton("🎤 OFF");
        btnCamara.addActionListener(e -> alternarCamara());
        btnMicro.addActionListener(e  -> alternarMicro());
        barraAudio = new JProgressBar(0, 100);
        barraAudio.setPreferredSize(new Dimension(100, 15));
        barraAudio.setForeground(new Color(46, 204, 113));
        barraAudio.setBackground(Color.DARK_GRAY);
        panelControlesVideo.add(btnCamara);
        panelControlesVideo.add(btnMicro);
        panelControlesVideo.add(new JLabel("🎤"));
        panelControlesVideo.add(barraAudio);
        wrapperVideo.add(contenedorVideos, "Center");
        wrapperVideo.add(panelControlesVideo, "South");
        add(wrapperVideo, "Center");

        panelDerecho = new JPanel(new BorderLayout());
        panelDerecho.setPreferredSize(new Dimension(380, 0));
        panelDerecho.setBorder(new EmptyBorder(0, 10, 15, 15));
        areaChat = new JTextPane();
        areaChat.setEditable(false);
        areaChat.putClientProperty("JEditorPane.honorDisplayProperties", Boolean.TRUE);
        areaChat.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 15));
        panelDerecho.add(new JScrollPane(areaChat), "Center");

        panelInferior = new JPanel(new BorderLayout(8, 0));
        panelInferior.setBorder(new EmptyBorder(10, 0, 0, 0));
        btnAbrirEmojis = new JButton("😊");
        btnAbrirEmojis.addActionListener(e -> {
            new SelectorEmoji(this, COLOR_PANEL, COLOR_TEXTO, emoji -> {
                campoMensaje.setText(campoMensaje.getText() + emoji);
                campoMensaje.requestFocus();
            }).setVisible(true);
        });
        campoMensaje = new JTextField();
        campoMensaje.addActionListener(e -> enviarTexto());
        btnEnviar = new JButton(">");
        btnEnviar.addActionListener(e -> enviarTexto());
        panelInferior.add(btnAbrirEmojis, "West");
        panelInferior.add(campoMensaje,   "Center");
        panelInferior.add(btnEnviar,      "East");
        panelDerecho.add(panelInferior, "South");
        add(panelDerecho, "East");
    }

    // ── UI helpers ────────────────────────────────────────────────────────────

    private void appendToPane(JTextPane tp, String msg) {
        SwingUtilities.invokeLater(() -> {
            try {
                StyledDocument doc = tp.getStyledDocument();
                Style style = tp.addStyle("s", null);
                boolean notif = msg.contains("ha entrado") || msg.contains("ha salido")
                             || msg.contains("---") || msg.contains("[ERROR]");
                StyleConstants.setItalic(style, notif);
                StyleConstants.setForeground(style, notif ? Color.GRAY : COLOR_TEXTO);
                doc.insertString(doc.getLength(), msg, style);
                tp.setCaretPosition(doc.getLength());
            } catch (Exception ignored) {}
        });
    }

    private void actualizarUI() {
        getContentPane().setBackground(COLOR_FONDO);
        panelSuperior.setBackground(COLOR_PANEL);
        ((JLabel) panelSuperior.getComponent(1)).setForeground(COLOR_TEXTO);
        panelDerecho.setBackground(COLOR_PANEL);
        areaChat.setBackground(COLOR_PANEL);
        areaChat.setForeground(COLOR_TEXTO);
        panelInferior.setBackground(COLOR_PANEL);
        panelControlesVideo.setBackground(COLOR_FONDO);
        campoMensaje.setBackground(COLOR_INPUT);
        campoMensaje.setForeground(COLOR_TEXTO);
        campoMensaje.setCaretColor(modoOscuro ? Color.WHITE : Color.BLACK);
        estilizarBoton(btnAbrirEmojis, COLOR_ACCENTO);
        estilizarBoton(btnModo,        COLOR_ACCENTO);
        estilizarBoton(btnEnviar,      COLOR_ACCENTO);
        estilizarBoton(btnSalir,       new Color(192, 57, 43));
        estilizarBoton(btnCamara, camaraActiva ? new Color(46, 204, 113) : new Color(231, 76, 60));
        estilizarBoton(btnMicro,  microActivo  ? new Color(46, 204, 113) : new Color(231, 76, 60));
        contenedorVideos.setBorder(BorderFactory.createLineBorder(COLOR_ACCENTO, 3));
        SwingUtilities.updateComponentTreeUI(this);
    }

    private void estilizarBoton(JButton btn, Color color) {
        btn.setFont(new Font("Segoe UI Emoji", Font.BOLD, 14));
        btn.setBackground(color);
        btn.setForeground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setContentAreaFilled(false);
        btn.setOpaque(true);
        btn.setFocusable(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 15, 8, 15));
    }

    private void alternarTema() {
        modoOscuro = !modoOscuro;
        btnModo.setText(modoOscuro ? "🌙" : "☀️");
        definirColores();
        actualizarUI();
    }

    private void definirColores() {
        if (modoOscuro) {
            COLOR_FONDO   = new Color(32,  34,  37);
            COLOR_PANEL   = new Color(47,  49,  54);
            COLOR_TEXTO   = new Color(220, 221, 222);
            COLOR_ACCENTO = new Color(114, 137, 218);
            COLOR_INPUT   = new Color(64,  68,  75);
        } else {
            COLOR_FONDO   = new Color(240, 242, 245);
            COLOR_PANEL   = new Color(255, 255, 255);
            COLOR_TEXTO   = new Color(30,  30,  30);
            COLOR_ACCENTO = new Color(0,   168, 132);
            COLOR_INPUT   = new Color(245, 245, 245);
        }
    }

    public static void main(String[] args) {
        System.setProperty("sun.java2d.opengl", "true");
        try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
        catch (Exception ignored) {}
        SwingUtilities.invokeLater(ClienteChat::new);
    }
}