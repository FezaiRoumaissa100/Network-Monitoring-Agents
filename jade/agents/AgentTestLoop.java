import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import java.util.Random;

public class AgentTestLoop extends Agent {

    protected void setup() {
        System.out.println("[TEST] AgentTestLoop démarré");

        addBehaviour(new CyclicBehaviour(this) {
            Random rand = new Random();

            public void action() {
                // Choisir aléatoirement le type d'alerte
                String[] types = {"CPU", "MEM", "BW"};
                String type = types[rand.nextInt(types.length)];

                float value = 0;
                float threshold = 0;

                switch(type) {
                    case "CPU":
                        threshold = 80.0f;
                        value = 80 + rand.nextFloat()*30; // 80 à 110%
                        break;
                    case "MEM":
                        threshold = 70.0f;
                        value = 70 + rand.nextFloat()*30; // 70 à 100%
                        break;
                    case "BW":
                        threshold = 50.0f;
                        value = 50 + rand.nextFloat()*50; // 50 à 100 Mbps
                        break;
                }

                // Construire le contenu
                String content = String.format(
                    "HOST:u2|TYPE:%s|VALUE:%.1f|THRESHOLD:%.1f|PROCESSES:N/A",
                    type, value, threshold
                );

                // Créer le message ACL
                ACLMessage msg = new ACLMessage(ACLMessage.INFORM);
                msg.addReceiver(new jade.core.AID("server-agent", jade.core.AID.ISLOCALNAME));
                msg.setConversationId("anomalie-" + type.toLowerCase());
                msg.setContent(content);

                // Envoyer
                send(msg);
                System.out.println("[TEST] Envoi alerte: " + content);

                // Pause aléatoire entre 5 et 15 secondes
                try {
                    Thread.sleep(5000 + rand.nextInt(10000));
                } catch (InterruptedException e) { }
            }
        });
    }
}
