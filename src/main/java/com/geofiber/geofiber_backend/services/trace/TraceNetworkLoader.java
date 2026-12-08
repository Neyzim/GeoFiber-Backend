package com.geofiber.geofiber_backend.services.trace;

import com.geofiber.geofiber_backend.repositories.box.BoxRepository;
import com.geofiber.geofiber_backend.repositories.cable.CableAttachmentRepository;
import com.geofiber.geofiber_backend.repositories.cable.CableRepository;
import com.geofiber.geofiber_backend.repositories.cable.FiberRepository;
import com.geofiber.geofiber_backend.repositories.cable.LooseTubeRepository;
import com.geofiber.geofiber_backend.repositories.connection.OpticalConnectionRepository;
import com.geofiber.geofiber_backend.repositories.customer.CustomerRepository;
import com.geofiber.geofiber_backend.repositories.olt.OltPortRepository;
import com.geofiber.geofiber_backend.repositories.olt.OltRepository;
import com.geofiber.geofiber_backend.repositories.serviceport.ServicePortRepository;
import com.geofiber.geofiber_backend.repositories.splice.SpliceRepository;
import com.geofiber.geofiber_backend.repositories.splitter.SplitterPortRepository;
import com.geofiber.geofiber_backend.repositories.splitter.SplitterRepository;
import com.geofiber.geofiber_backend.repositories.termination.FiberTerminationRepository;
import com.geofiber.geofiber_backend.repositories.tray.TrayRepository;
import org.springframework.stereotype.Component;

/**
 * Carrega a rede do provedor de uma vez, uma consulta por tabela, para o rastreio andar na memória
 * (roteiro §1.3, item 11). O isolamento por provedor (RLS) limita as linhas. As tabelas que só são
 * alcançadas por associação (caixas, OLTs, cabos, tubos, bandejas) são lidas antes para ficarem no
 * contexto de persistência: a navegação depois não consulta o banco. Precisa de uma transação aberta;
 * a rede vale só dentro dela.
 */
@Component
class TraceNetworkLoader {
    private final BoxRepository boxes;
    private final OltRepository olts;
    private final OltPortRepository oltPorts;
    private final CableRepository cables;
    private final LooseTubeRepository tubes;
    private final TrayRepository trays;
    private final FiberRepository fibers;
    private final FiberTerminationRepository terminations;
    private final OpticalConnectionRepository connections;
    private final SpliceRepository splices;
    private final SplitterRepository splitters;
    private final SplitterPortRepository splitterPorts;
    private final ServicePortRepository servicePorts;
    private final CustomerRepository customers;
    private final CableAttachmentRepository attachments;

    TraceNetworkLoader(BoxRepository boxes, OltRepository olts, OltPortRepository oltPorts, CableRepository cables,
                       LooseTubeRepository tubes, TrayRepository trays, FiberRepository fibers,
                       FiberTerminationRepository terminations, OpticalConnectionRepository connections,
                       SpliceRepository splices, SplitterRepository splitters, SplitterPortRepository splitterPorts,
                       ServicePortRepository servicePorts, CustomerRepository customers,
                       CableAttachmentRepository attachments) {
        this.boxes = boxes;
        this.olts = olts;
        this.oltPorts = oltPorts;
        this.cables = cables;
        this.tubes = tubes;
        this.trays = trays;
        this.fibers = fibers;
        this.terminations = terminations;
        this.connections = connections;
        this.splices = splices;
        this.splitters = splitters;
        this.splitterPorts = splitterPorts;
        this.servicePorts = servicePorts;
        this.customers = customers;
        this.attachments = attachments;
    }

    TraceNetwork load() {
        boxes.findAll();
        olts.findAll();
        oltPorts.findAll();
        cables.findAll();
        tubes.findAll();
        trays.findAll();
        return new TraceNetwork(fibers.findAll(), terminations.findAll(), connections.findAll(), splices.findAll(),
            splitters.findAll(), splitterPorts.findAll(), servicePorts.findAll(), customers.findAll(),
            attachments.findAll());
    }
}
