package cliente;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.function.Consumer;

public class SelectorEmoji extends JDialog {
    public SelectorEmoji(Frame padre, Color fondo, Color texto, Consumer<String> alSeleccionar) {
        super(padre, "Selector de Emojis Professional", true);
        setSize(400, 500);
        setLayout(new BorderLayout());
        setLocationRelativeTo(padre);
        getContentPane().setBackground(fondo);

        JTabbedPane pestañas = new JTabbedPane();
        pestañas.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 14));

        String[][] categorias = {
            {"😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇", "🙂", "🙃", "😉", "😌", "😍", "🥰", "😘", "😗", "😙", "😚", "😋", "😛", "😝", "😜", "🤪", "🤨", "🧐", "🤓", "😎", "🤩", "🥳", "😏", "😒", "😞", "😔", "😟", "😕", "🙁", "☹️", "😣", "😖", "😫", "😩", "🥺", "😢", "😭", "😤", "😠", "😡", "🤬", "🤯", "😳", "🥵", "🥶", "😱", "😨", "😰", "😥", "😓", "🤗", "🤔", "🤭", "🤫", "🤥", "😶", "😐", "😑", "😬", "🙄", "😯", "😦", "😧", "😮", "😲", "🥱", "😴", "🤤", "😪", "😵", "🤐", "🥴", "🤢", "🤮", "🤧", "😷", "🤒", "🤕", "🤑", "🤠", "😈", "👿", "👹", "👺", "🤡", "💩", "👻", "💀", "☠️", "👽", "👾", "🤖", "🎃", "😺", "😸", "😹", "😻", "😼", "😽", "🙀", "😿", "😾"},
            {"👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤏", "✌️", "🤞", "🤟", "🤘", "🤙", "👈", "👉", "👆", "🖕", "👇", "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜", "👏", "🙌", "👐", "🤲", "🤝", "🙏", "✍️", "💅", "🤳", "💪", "🦾", "🦵", "🦿", "👣", "👂", "🦻", "👃", "🧠", "🦷", "🦴", "👀", "👁️", "👅", "👄", "💋", "🩸"},
            {"❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔", "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝", "💟", "☮️", "✝️", "☪️", "🕉️", "☸️", "✡️", "🔯", "🕎", "☯️", "☦️", "🛐", "⛎", "♈", "♉", "♊", "♋", "♌", "♍", "♎", "♏", "♐", "♑", "♒", "♓", "⚛️", "☣️", "☢️", "🚀", "🔥", "✨", "🎉", "💻", "📱"}
        };
        
        String[] nombresCat = {"Caras", "Gesto", "Especial"};

        for (int i = 0; i < categorias.length; i++) {
            JPanel panelGrid = new JPanel(new GridLayout(0, 6, 2, 2));
            panelGrid.setBackground(fondo);
            for (String emoji : categorias[i]) {
                JButton btn = new JButton(emoji);
                
                // Configuración de Estilo para Emojis a Color
                btn.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 24)); 
                btn.setBackground(fondo);
                btn.setForeground(texto);
                btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
                
                // Eliminar efectos de foco y bordes de Windows
                btn.setFocusable(false);
                btn.setFocusPainted(false);
                btn.setBorderPainted(false);
                btn.setContentAreaFilled(false);
                btn.setOpaque(true);
                btn.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

                btn.addActionListener(e -> alSeleccionar.accept(emoji));
                panelGrid.add(btn);
            }
            pestañas.addTab(nombresCat[i], new JScrollPane(panelGrid));
        }

        add(pestañas, BorderLayout.CENTER);
        
        JButton btnCerrar = new JButton("Cerrar Selector");
        btnCerrar.addActionListener(e -> dispose());
        add(btnCerrar, BorderLayout.SOUTH);
    }
}