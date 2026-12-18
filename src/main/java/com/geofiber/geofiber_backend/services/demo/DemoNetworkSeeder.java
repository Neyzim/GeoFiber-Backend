package com.geofiber.geofiber_backend.services.demo;

import com.geofiber.geofiber_backend.dto.box.BoxRequest;
import com.geofiber.geofiber_backend.dto.box.BoxResponse;
import com.geofiber.geofiber_backend.dto.cable.CableAttachmentRequest;
import com.geofiber.geofiber_backend.dto.cable.CableRequest;
import com.geofiber.geofiber_backend.dto.cable.FiberResponse;
import com.geofiber.geofiber_backend.dto.cable.LooseTubeRequest;
import com.geofiber.geofiber_backend.dto.customer.CustomerRequest;
import com.geofiber.geofiber_backend.dto.geo.CoordinateDto;
import com.geofiber.geofiber_backend.dto.olt.OltPortRequest;
import com.geofiber.geofiber_backend.dto.olt.OltRequest;
import com.geofiber.geofiber_backend.dto.olt.OltResponse;
import com.geofiber.geofiber_backend.dto.readmodel.CableStructureRequest;
import com.geofiber.geofiber_backend.dto.readmodel.CableStructureResponse;
import com.geofiber.geofiber_backend.dto.serviceport.ServicePortResponse;
import com.geofiber.geofiber_backend.dto.splice.SpliceRequest;
import com.geofiber.geofiber_backend.dto.splitter.SplitterPortResponse;
import com.geofiber.geofiber_backend.dto.splitter.SplitterPortUpdateRequest;
import com.geofiber.geofiber_backend.dto.splitter.SplitterRequest;
import com.geofiber.geofiber_backend.dto.splitter.SplitterResponse;
import com.geofiber.geofiber_backend.dto.tray.TrayRequest;
import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.enums.FiberStatusEnum;
import com.geofiber.geofiber_backend.enums.InfrastructureStatusEnum;
import com.geofiber.geofiber_backend.enums.OpticalColorEnum;
import com.geofiber.geofiber_backend.enums.SplitterRatioEnum;
import com.geofiber.geofiber_backend.enums.box.BoxTypeEnum;
import com.geofiber.geofiber_backend.enums.cable.CableAttachmentRoleEnum;
import com.geofiber.geofiber_backend.enums.cable.CableRoleEnum;
import com.geofiber.geofiber_backend.enums.customer.CustomerStatusEnum;
import com.geofiber.geofiber_backend.services.audit.AuditSwitch;
import com.geofiber.geofiber_backend.services.box.BoxService;
import com.geofiber.geofiber_backend.services.cable.CableAttachmentService;
import com.geofiber.geofiber_backend.services.cable.CableService;
import com.geofiber.geofiber_backend.services.cable.FiberService;
import com.geofiber.geofiber_backend.services.customer.CustomerService;
import com.geofiber.geofiber_backend.services.olt.OltPortService;
import com.geofiber.geofiber_backend.services.olt.OltService;
import com.geofiber.geofiber_backend.services.readmodel.CableStructureService;
import com.geofiber.geofiber_backend.services.serviceport.ServicePortService;
import com.geofiber.geofiber_backend.services.splice.SpliceService;
import com.geofiber.geofiber_backend.services.splitter.SplitterService;
import com.geofiber.geofiber_backend.services.tray.TrayService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Monta a rede de exemplo de uma demonstração: 1 OLT, 1 CEO, 3 CTOs, 2 cabos e 15 clientes, só pelos
 * services de rede. Precisa ser chamado com o provedor ({@code TenantContext}) e o usuário
 * ({@code SecurityContextHolder}) do visitante já preenchidos.
 */
@Component
public class DemoNetworkSeeder {
    private static final String[] CTO_NAMES = {"CTO-01", "CTO-02", "CTO-03"};
    private static final double[][] CTO_POINTS = {{-46.6305, -23.5480}, {-46.6290, -23.5472}, {-46.6275, -23.5465}};
    /** Clientes por CTO (ocupam as portas 1..n) e qual porta está bloqueada (0 = nenhuma). */
    private static final int[] CTO_CUSTOMERS = {6, 5, 2};
    private static final int[] CTO_BLOCKED_PORT = {5, 4, 0};
    private static final int CANCELLED_CUSTOMERS = 2;

    private final OltService olts;
    private final OltPortService oltPorts;
    private final BoxService boxes;
    private final CableService cables;
    private final CableAttachmentService attachments;
    private final CableStructureService structures;
    private final FiberService fibers;
    private final TrayService trays;
    private final SpliceService splices;
    private final SplitterService splitters;
    private final ServicePortService servicePorts;
    private final CustomerService customers;
    private final AuditSwitch audit;

    public DemoNetworkSeeder(
        OltService olts, OltPortService oltPorts, BoxService boxes, CableService cables,
        CableAttachmentService attachments, CableStructureService structures, FiberService fibers,
        TrayService trays, SpliceService splices, SplitterService splitters,
        ServicePortService servicePorts, CustomerService customers, AuditSwitch audit
    ) {
        this.audit = audit;
        this.olts = olts;
        this.oltPorts = oltPorts;
        this.boxes = boxes;
        this.cables = cables;
        this.attachments = attachments;
        this.structures = structures;
        this.fibers = fibers;
        this.trays = trays;
        this.splices = splices;
        this.splitters = splitters;
        this.servicePorts = servicePorts;
        this.customers = customers;
    }

    /** Estado de uma montagem: o componente é singleton, então nada fica em campos. */
    private static final class Network {
        OltResponse olt;
        BoxResponse ceo;
        final List<BoxResponse> ctos = new ArrayList<>();
        CableStructureResponse.Tube trunk;
        CableStructureResponse.Tube distribution;
    }

    /** A rede de exemplo não é ação do visitante: fica fora do histórico de alterações. */
    @Transactional
    public void seed() {
        audit.offForCurrentTransaction();
        Network net = new Network();
        olt(net);
        boxes(net);
        cables(net);
        wiring(net);
        customers(net);
    }

    private void olt(Network net) {
        net.olt = olts.create(new OltRequest("OLT Central", null, InfrastructureStatusEnum.ACTIVE, null,
            point(-46.6340, -23.5500)));
    }

    private void boxes(Network net) {
        net.ceo = boxes.create(new BoxRequest("CEO-01", null, BoxTypeEnum.CEO, null, null, 2, null, null, null,
            point(-46.6320, -23.5490)));
        for (int i = 0; i < CTO_NAMES.length; i++) {
            net.ctos.add(boxes.create(new BoxRequest(CTO_NAMES[i], null, BoxTypeEnum.CTO, null, 8, null, null,
                null, null, point(CTO_POINTS[i][0], CTO_POINTS[i][1]))));
        }
    }

    private void cables(Network net) {
        UUID trunkId = cables.create(new CableRequest("Tronco 01", null, CableRoleEnum.FEEDER, null, null, null, 12,
            List.of(point(-46.6340, -23.5500), point(-46.6320, -23.5490)))).id();
        net.trunk = structures.create(trunkId, structureOf12()).tubes().get(0);
        attachments.replace(trunkId, List.of(
            new CableAttachmentRequest(CableAttachmentRoleEnum.START, null, net.olt.id()),
            new CableAttachmentRequest(CableAttachmentRoleEnum.END, net.ceo.id(), null)));

        List<CoordinateDto> route = new ArrayList<>();
        route.add(point(-46.6320, -23.5490));
        for (double[] p : CTO_POINTS) {
            route.add(point(p[0], p[1]));
        }
        UUID distributionId = cables.create(new CableRequest("Distribuição 01", null, CableRoleEnum.DISTRIBUTION,
            null, null, null, 12, route)).id();
        net.distribution = structures.create(distributionId, structureOf12()).tubes().get(0);
        attachments.replace(distributionId, List.of(
            new CableAttachmentRequest(CableAttachmentRoleEnum.START, net.ceo.id(), null),
            new CableAttachmentRequest(CableAttachmentRoleEnum.PASS_THROUGH, net.ctos.get(0).id(), null),
            new CableAttachmentRequest(CableAttachmentRoleEnum.PASS_THROUGH, net.ctos.get(1).id(), null),
            new CableAttachmentRequest(CableAttachmentRoleEnum.END, net.ctos.get(2).id(), null)));
    }

    private void wiring(Network net) {
        UUID trunk1 = fiber(net.trunk, 1);
        UUID trunk2 = fiber(net.trunk, 2);

        oltPorts.create(net.olt.id(), new OltPortRequest(1, 1, null, trunk1, FiberEndEnum.A));
        oltPorts.create(net.olt.id(), new OltPortRequest(1, 2, null, trunk2, FiberEndEnum.A));

        trays.create(net.ceo.id(), new TrayRequest(1, 12));
        SplitterResponse ceoSplitter = splitters.create(net.ceo.id(),
            new SplitterRequest(SplitterRatioEnum.RATIO_1_8, true, null, false, null));
        linkPort(ceoSplitter, port(ceoSplitter, 1), trunk1, FiberEndEnum.B);
        for (int n = 1; n <= CTO_NAMES.length; n++) {
            // Saídas do splitter: portas 2..N+1; na tela, saídas 1..N.
            linkPort(ceoSplitter, port(ceoSplitter, n + 1), fiber(net.distribution, n), FiberEndEnum.A);
        }

        for (int n = 1; n <= CTO_NAMES.length; n++) {
            SplitterResponse splitter = splitters.create(net.ctos.get(n - 1).id(),
                new SplitterRequest(SplitterRatioEnum.RATIO_1_8, true, null, null, null));
            linkPort(splitter, port(splitter, 1), fiber(net.distribution, n), FiberEndEnum.B);
        }

        // Tronco 2 (PON 2) chega à CEO e segue na Distribuição 5, cuja ponta B fica solta.
        splices.create(net.ceo.id(), new SpliceRequest(1, 1, null, trunk2, FiberEndEnum.B,
            fiber(net.distribution, 5), FiberEndEnum.A));

        fibers.updateStatus(net.distribution.id(), fiber(net.distribution, 6), FiberStatusEnum.BROKEN);
    }

    private void customers(Network net) {
        int number = 0;
        for (int c = 0; c < net.ctos.size(); c++) {
            BoxResponse cto = net.ctos.get(c);
            List<ServicePortResponse> ports = servicePorts.findByBox(cto.id()).stream()
                .sorted(Comparator.comparing(ServicePortResponse::portNumber)).toList();
            for (int p = 0; p < CTO_CUSTOMERS[c]; p++) {
                CustomerStatusEnum status = p + 1 == CTO_BLOCKED_PORT[c]
                    ? CustomerStatusEnum.BLOCKED : CustomerStatusEnum.ACTIVE;
                customer(++number, cto, status, ports.get(p).id());
            }
        }
        for (int k = 0; k < CANCELLED_CUSTOMERS; k++) {
            // Cancelado não envia porta: o cliente fica só como histórico.
            customer(++number, net.ctos.get(2), CustomerStatusEnum.CANCELLED, null);
        }
    }

    private void customer(int number, BoxResponse cto, CustomerStatusEnum status, UUID servicePortId) {
        // Perto da CTO, espalhado em volta (até 0.0004 grau).
        double dLon = ((number * 7) % 9 - 4) * 0.0001;
        double dLat = ((number * 5) % 9 - 4) * 0.0001;
        customers.create(new CustomerRequest("Cliente " + String.format("%02d", number),
            String.format("DEMO-%03d", number), null,
            point(cto.location().longitude() + dLon, cto.location().latitude() + dLat), status, servicePortId));
    }

    private static CableStructureRequest structureOf12() {
        return new CableStructureRequest(List.of(new LooseTubeRequest(1, 12, OpticalColorEnum.GREEN)));
    }

    /** Fibra pelo número absoluto no cabo (o cabo tem um tubo só). */
    private static UUID fiber(CableStructureResponse.Tube tube, int absoluteNumber) {
        return tube.fibers().stream()
            .filter(f -> f.absoluteNumber() == absoluteNumber)
            .map(FiberResponse::id)
            .findFirst().orElseThrow();
    }

    private static SplitterPortResponse port(SplitterResponse splitter, int portNumber) {
        return splitter.ports().stream().filter(p -> p.portNumber() == portNumber).findFirst().orElseThrow();
    }

    /** O PUT substitui a atenuação, então reenvia a atual. */
    private void linkPort(SplitterResponse splitter, SplitterPortResponse port, UUID fiberId, FiberEndEnum end) {
        splitters.updatePort(splitter.id(), port.id(),
            new SplitterPortUpdateRequest(port.attenuationDb(), port.status(), fiberId, end));
    }

    private static CoordinateDto point(double longitude, double latitude) {
        return new CoordinateDto(longitude, latitude);
    }
}
