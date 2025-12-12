#!/usr/bin/python3
"""
Topologie TP - Détection d'anomalies
Configuration OPTIMISÉE pour VM 6 CPUs / 10 GB RAM
Chaque utilisateur a 1 CPU dédié = 100% utilisable
"""
from mininet.net import Mininet
from mininet.node import CPULimitedHost, Controller
from mininet.cli import CLI
from mininet.link import TCLink
from mininet.log import setLogLevel, info

def createTPNetwork():
    """Crée le réseau pour le TP"""
    info('*** Création du réseau\n')
    
    net = Mininet(
        host=CPULimitedHost,
        link=TCLink,
    )

    info('*** Ajout du switch\n')
    s1 = net.addSwitch('s1')

    info('*** Ajout des hosts - Configuration pour 6 CPUs\n')
    
    # Utilisateur 1 : 1 CPU dédié (core 0)
    u1 = net.addHost(
        'u1',
        ip='10.0.0.1/24',
        cpu=1.0,      # 1 CPU complet = 100% disponible
        cores='0',    # Utilise uniquement le CPU core 0
        mem=1024      # 1 GB RAM
    )

    # Utilisateur 2 : 1 CPU dédié (core 1)
    # C'est lui qu'on va tester avec stress pour générer des anomalies
    u2 = net.addHost(
        'u2',
        ip='10.0.0.2/24',
        cpu=1.0,      # 1 CPU complet = 100% disponible
        cores='1',    # Utilise uniquement le CPU core 1
        mem=1024      # 1 GB RAM
    )

    # Utilisateur 3 : 1 CPU dédié (core 2)
    u3 = net.addHost(
        'u3',
        ip='10.0.0.3/24',
        cpu=1.0,      # 1 CPU complet = 100% disponible
        cores='2',    # Utilise uniquement le CPU core 2
        mem=1024      # 1 GB RAM
    )

    # Serveur admin : pas de limitation (utilise les CPUs restants)
    server = net.addHost(
        'server',
        ip='10.0.0.100/24',
        cpu=None,     # Pas de limite CPU (utilise le reste disponible)
        mem=4096      # 4 GB RAM
    )

    info('*** Création des liens avec QoS\n')
    
    # Liens utilisateurs : bande passante limitée (simulation réseau réaliste)
    net.addLink(
        u1, s1, 
        bw=10,              # 10 Mbps (limité)
        delay='5ms',        # 5ms de latence
        loss=0,             # Pas de perte de paquets
        max_queue_size=100  # File d'attente limitée
    )
    
    net.addLink(
        u2, s1, 
        bw=10,              # 10 Mbps (limité)
        delay='5ms',
        loss=0,
        max_queue_size=100
    )
    
    net.addLink(
        u3, s1, 
        bw=10,              # 10 Mbps (limité)
        delay='5ms',
        loss=0,
        max_queue_size=100
    )
    
    # Lien serveur : haute performance
    net.addLink(
        server, s1, 
        bw=100,             # 100 Mbps (rapide)
        delay='2ms',        # Latence faible
        loss=0
    )

    info('*** Démarrage du réseau\n')
    net.start()

    # Configuration du switch en mode standalone (pas de contrôleur OpenFlow nécessaire)
    info('*** Configuration du switch\n')
    s1.cmd('ovs-vsctl set-fail-mode s1 standalone')

    # Affichage de la configuration
    info('\n' + '='*70 + '\n')
    info('RÉSEAU TP - Configuration Optimisée pour VM 6 CPUs\n')
    info('='*70 + '\n')
    info('UTILISATEURS (isolation CPU stricte):\n')
    info('  u1     : 10.0.0.1   | CPU core 0 | 10 Mbps | 1 GB RAM\n')
    info('  u2     : 10.0.0.2   | CPU core 1 | 10 Mbps | 1 GB RAM ← CIBLE TESTS\n')
    info('  u3     : 10.0.0.3   | CPU core 2 | 10 Mbps | 1 GB RAM\n')
    info('\n')
    info('SERVEUR (JADE + Base de données):\n')
    info('  server : 10.0.0.100 | CPUs restants (3,4,5) | 100 Mbps | 4 GB RAM\n')
    info('='*70 + '\n')
    info('TOTAL: 3 CPUs users + CPUs restants pour server = 7 GB RAM utilisés\n')
    info('='*70 + '\n\n')

    # Test de connectivité
    info('*** Test de connectivité\n')
    net.pingAll()


    info('*** Console Mininet prête\n')
    CLI(net)

    info('*** Arrêt du réseau\n')
    net.stop()

if __name__ == '__main__':
    setLogLevel('info')
    createTPNetwork()