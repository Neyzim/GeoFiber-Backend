package com.geofiber.geofiber_backend.services.trace;

import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TraceBranch;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TraceBreak;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TraceCustomer;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TraceItem;
import com.geofiber.geofiber_backend.dto.trace.TraceResponse.TraceStep;
import com.geofiber.geofiber_backend.entities.cable.FiberEntity;
import com.geofiber.geofiber_backend.entities.connection.OpticalConnectionEntity;
import com.geofiber.geofiber_backend.entities.customer.CustomerEntity;
import com.geofiber.geofiber_backend.entities.serviceport.ServicePortEntity;
import com.geofiber.geofiber_backend.entities.splitter.SplitterEntity;
import com.geofiber.geofiber_backend.entities.splitter.SplitterPortEntity;
import com.geofiber.geofiber_backend.entities.termination.FiberTerminationEntity;
import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.enums.PortDirectionEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceBranchStatusEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceBreakReasonEnum;
import com.geofiber.geofiber_backend.enums.trace.TraceItemKindEnum;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Percurso do sinal. A rede é uma cadeia: cada ponta tem a fibra e uma única ligação (porta,
 * conexão óptica ou nada). Por isso não há escolha ao andar, exceto na entrada de splitter, onde
 * a descida se abre em todas as saídas. Cada ponto é visitado uma vez; passar do limite para.
 *
 * <p>Cada método que anda termina a chamada com outro método de andar ou com uma quebra, então
 * uma quebra encerra o caminho sem estado extra.
 */
final class TraceWalk {
    private final TraceNetwork net;
    private final Set<UUID> visited;
    private final int maxSteps;
    /** Passo de onde o próximo passo vem (pai na árvore); nulo no começo. */
    private String current;
    /** Saída do splitter que o próximo passo abre, quando ele é o primeiro de um ramo. */
    private Integer pendingOutput;
    /** Perda da saída do splitter, posta no primeiro passo do ramo. */
    private Double pendingAttenuation;
    /** O resumo {@code branches} vem só do primeiro splitter da descida. */
    private boolean branchesRecorded;
    private boolean depthLimitReported;
    /** Saída do primeiro splitter que está sendo andada; marca as quebras dela. Nula no tronco. */
    private Integer currentBranch;
    /** Calcular o pedaço de cabo de cada passo (o impacto não usa e desliga). */
    private boolean geometry = true;
    private final List<TraceStep> steps = new ArrayList<>();
    private final List<TraceBreak> breaks = new ArrayList<>();
    private final List<TraceCustomer> customers = new ArrayList<>();
    private final List<TraceBranch> branches = new ArrayList<>();
    private final Set<UUID> cableIds = new HashSet<>();
    private final Set<UUID> boxIds = new HashSet<>();
    private final Set<UUID> oltIds = new HashSet<>();
    private final Set<UUID> oltPortIds = new HashSet<>();
    /** Cabos e caixas na ordem em que o caminho passa (ver {@link UpstreamPath#order()}). */
    private final List<UUID> order = new ArrayList<>();
    private boolean reachedOlt;

    TraceWalk(TraceNetwork net, Set<UUID> visited, int maxSteps) {
        this.net = net;
        this.visited = visited;
        this.maxSteps = maxSteps;
    }

    /** Sem o pedaço de cabo nos passos: para quem só precisa do caminho (impacto). */
    TraceWalk withoutGeometry() {
        this.geometry = false;
        return this;
    }

    List<TraceStep> steps() {
        return steps;
    }

    List<TraceBreak> breaks() {
        return breaks;
    }

    List<TraceCustomer> customers() {
        return customers;
    }

    List<TraceBranch> branches() {
        return branches;
    }

    boolean reachedOlt() {
        return reachedOlt;
    }

    /** Cabos, caixas e OLTs atravessados pelos passos registrados até agora. */
    UpstreamPath upstreamPath() {
        return new UpstreamPath(cableIds, boxIds, oltIds, oltPortIds, order);
    }

    /** Clientes alcançados na árvore inteira. */
    int customerTotal() {
        return customers.size();
    }

    boolean hasAnyBreak() {
        return !breaks.isEmpty();
    }

    // ---------- pontos de partida ----------

    void visit(FiberTerminationEntity termination) {
        visited.add(termination.getId());
    }

    /** Partindo de uma ponta: se a direção pede a ligação dela, anda pela ligação; senão, pela fibra. */
    void fromFiberEnd(FiberTerminationEntity termination, boolean upstream) {
        FiberEndEnum wanted = upstream ? FiberEndEnum.A : FiberEndEnum.B;
        if (termination.getFiberEnd() == wanted) {
            attach(termination);
        } else {
            cross(termination);
        }
    }

    /** Partindo da fibra inteira: o primeiro passo é a própria fibra, depois a ligação do lado pedido. */
    void fromFiber(FiberEntity fiber, boolean upstream) {
        FiberTerminationEntity a = net.end(fiber, FiberEndEnum.A);
        FiberTerminationEntity b = net.end(fiber, FiberEndEnum.B);
        visited.add(a.getId());
        visited.add(b.getId());
        if (addStep(upstream ? net.cableStep(b, a, geometry) : net.cableStep(a, b, geometry))) {
            attach(upstream ? a : b);
        }
    }

    /** Partindo de uma conexão (fusão ou conector): sai pelo lado pedido, sem voltar por ela. */
    void fromConnection(OpticalConnectionEntity connection, boolean upstream) {
        FiberEndEnum wanted = upstream ? FiberEndEnum.B : FiberEndEnum.A;
        FiberTerminationEntity a = connection.getTerminationA();
        FiberTerminationEntity b = connection.getTerminationB();
        visited.add(a.getId());
        visited.add(b.getId());
        FiberTerminationEntity side = a.getFiberEnd() == wanted ? a : b.getFiberEnd() == wanted ? b : a;
        cross(side);
    }

    /** Entrada de splitter sem sinal (usado quando o ponto de partida é o próprio splitter). */
    void noSignal(TraceItem at) {
        addBreak(new TraceBreak(TraceBreakReasonEnum.NO_SIGNAL, at));
    }

    /**
     * Descida pelo splitter: segue por cada saída, na numeração 1..N, como filha do passo corrente.
     * No primeiro splitter da descida, também resume cada saída em {@code branches}.
     */
    void summarizeOutputs(SplitterEntity splitter) {
        boolean record = !branchesRecorded;
        branchesRecorded = true;
        String parent = current;
        for (SplitterPortEntity output : net.outputsOf(splitter)) {
            int customersBefore = customers.size();
            int breaksBefore = breaks.size();
            int stepsBefore = steps.size();
            current = parent;
            pendingOutput = output.getPortNumber() - 1;
            pendingAttenuation = output.getAttenuationDb();
            if (record) {
                currentBranch = pendingOutput;
            }
            outputDown(output);
            pendingOutput = null;
            pendingAttenuation = null;
            if (record) {
                currentBranch = null;
                int count = customers.size() - customersBefore;
                TraceBranchStatusEnum status = depthLimitReported ? TraceBranchStatusEnum.TRUNCATED
                    : branchStatus(count, breaks.subList(breaksBefore, breaks.size()), steps.subList(stepsBefore, steps.size()));
                branches.add(new TraceBranch(output.getPortNumber() - 1, status, count, output.getId()));
            }
        }
        current = parent;
    }

    /** Cliente alcançado; senão quebra de verdade (não só porta vazia); senão passou por cabo; senão livre. */
    private static TraceBranchStatusEnum branchStatus(int customerCount, List<TraceBreak> branchBreaks,
                                                      List<TraceStep> branchSteps) {
        if (customerCount > 0) {
            return TraceBranchStatusEnum.CUSTOMERS;
        }
        if (branchBreaks.stream().anyMatch(item -> item.reason() != TraceBreakReasonEnum.NO_CUSTOMER)) {
            return TraceBranchStatusEnum.BROKEN;
        }
        if (branchSteps.stream().anyMatch(step -> step.kind() == TraceItemKindEnum.CABLE)) {
            return TraceBranchStatusEnum.CONNECTED;
        }
        return TraceBranchStatusEnum.FREE;
    }

    /** Subida que atravessa o splitter pela saída: passa pelo splitter e segue pela entrada. */
    void upFromOutput(SplitterEntity splitter) {
        if (addStep(net.splitterStep(splitter))) {
            boxIds.add(splitter.getBox().getId());
            order.add(splitter.getBox().getId());
            upThroughInput(splitter);
        }
    }

    /** Saída de splitter descendo: porta de atendimento, ou fibra ligada à saída; livre não anda. */
    void outputDown(SplitterPortEntity output) {
        ServicePortEntity servicePort = net.servicePortOf(output);
        if (servicePort != null) {
            if (!net.hasSignalSource(output.getSplitter())) {
                noSignal(net.portItem(output));
            }
            serviceArrival(servicePort);
            return;
        }
        SplitterPortEntity fed = net.fedInputOf(output);
        if (fed != null) {
            feedDown(output, fed);
            return;
        }
        FiberTerminationEntity termination = net.terminationOf(output);
        if (termination == null) {
            return;
        }
        if (!net.hasSignalSource(output.getSplitter())) {
            noSignal(net.portItem(output));
        }
        if (!visited.add(termination.getId())) {
            addBreak(loopAt(termination));
            return;
        }
        cross(termination);
    }

    /** Saída ligada à entrada de outro splitter (RN-47): passa a ele e abre as saídas dele. */
    private void feedDown(SplitterPortEntity output, SplitterPortEntity fed) {
        if (!net.hasSignalSource(output.getSplitter())) {
            noSignal(net.portItem(output));
        }
        if (!visited.add(fed.getId())) {
            addBreak(new TraceBreak(TraceBreakReasonEnum.LOOP, net.portItem(fed)));
            return;
        }
        SplitterEntity next = fed.getSplitter();
        if (addStep(net.splitterStep(next))) {
            boxIds.add(next.getBox().getId());
            order.add(next.getBox().getId());
            summarizeOutputs(next);
        }
    }

    /**
     * Começo subindo pela entrada do splitter: pela saída do splitter que a alimenta (RN-47), ou pela
     * fibra ligada a ela. Sem nenhum dos dois, não há o que andar.
     */
    void upFromInputIfAny(SplitterEntity splitter) {
        SplitterPortEntity input = net.inputOf(splitter);
        if (input == null) {
            return;
        }
        SplitterPortEntity feeder = net.feederOf(input);
        if (feeder != null) {
            visited.add(input.getId());
            upFromOutput(feeder.getSplitter());
            return;
        }
        FiberTerminationEntity termination = net.terminationOf(input);
        if (termination != null) {
            visit(termination);
            cross(termination);
        }
    }

    // ---------- andar ----------

    /** Atravessa a fibra da ponta até a ponta irmã e segue por ela. */
    void cross(FiberTerminationEntity termination) {
        FiberTerminationEntity other = net.otherEnd(termination);
        if (!addStep(net.cableStep(termination, other, geometry))) {
            return;
        }
        cableIds.add(termination.getFiber().getCable().getId());
        order.add(termination.getFiber().getCable().getId());
        if (!visited.add(other.getId())) {
            addBreak(loopAt(other));
            return;
        }
        attach(other);
    }

    /** Chegou à ponta vinda da fibra: segue pela ligação dela. */
    private void attach(FiberTerminationEntity termination) {
        if (termination.getOltPort() != null) {
            if (addStep(net.oltPortStep(termination.getOltPort()))) {
                reachedOlt = true;
                oltIds.add(termination.getOltPort().getOlt().getId());
                oltPortIds.add(termination.getOltPort().getId());
            }
            return;
        }
        if (termination.getServicePort() != null) {
            serviceArrival(termination.getServicePort());
            return;
        }
        if (termination.getSplitterPort() != null) {
            splitterArrival(termination.getSplitterPort());
            return;
        }
        OpticalConnectionEntity connection = net.connectionOf(termination);
        if (connection == null) {
            addBreak(new TraceBreak(TraceBreakReasonEnum.NO_CONNECTION, net.endItem(termination)));
            return;
        }
        FiberTerminationEntity partner = connection.getTerminationA().getId().equals(termination.getId())
            ? connection.getTerminationB() : connection.getTerminationA();
        if (!addStep(net.boxStep(connection))) {
            return;
        }
        boxIds.add(connection.getBox().getId());
        order.add(connection.getBox().getId());
        if (!visited.add(partner.getId())) {
            addBreak(loopAt(partner));
            return;
        }
        cross(partner);
    }

    private void splitterArrival(SplitterPortEntity port) {
        if (port.getDirection() == PortDirectionEnum.INPUT) {
            if (addStep(net.splitterStep(port.getSplitter()))) {
                summarizeOutputs(port.getSplitter());
            }
        } else {
            upFromOutput(port.getSplitter());
        }
    }

    /** Subindo pela entrada do splitter: pela saída do splitter que a alimenta, ou pela fibra ligada a ela. */
    void upThroughInput(SplitterEntity splitter) {
        SplitterPortEntity input = net.inputOf(splitter);
        SplitterPortEntity feeder = input == null ? null : net.feederOf(input);
        if (feeder != null) {
            if (!visited.add(input.getId())) {
                addBreak(new TraceBreak(TraceBreakReasonEnum.LOOP, net.portItem(input)));
                return;
            }
            upFromOutput(feeder.getSplitter());
            return;
        }
        FiberTerminationEntity termination = input == null ? null : net.terminationOf(input);
        if (termination == null) {
            noSignal(net.splitterItem(splitter));
            return;
        }
        if (!visited.add(termination.getId())) {
            addBreak(loopAt(termination));
            return;
        }
        cross(termination);
    }

    private void serviceArrival(ServicePortEntity servicePort) {
        TraceStep step = net.servicePortStep(servicePort);
        if (!addStep(step)) {
            return;
        }
        CustomerEntity customer = net.customerOf(servicePort);
        if (customer == null) {
            addBreak(new TraceBreak(TraceBreakReasonEnum.NO_CUSTOMER, TraceNetwork.itemOf(step)));
        } else {
            customers.add(new TraceCustomer(customer.getId(), customer.getName()));
        }
    }

    // ---------- registro ----------

    /**
     * Acrescenta um passo como filho do corrente, que passa a ser ele. No limite, registra a quebra
     * (uma vez só na resposta) e devolve falso.
     */
    private boolean addStep(TraceStep step) {
        if (steps.size() >= maxSteps) {
            if (!depthLimitReported) {
                depthLimitReported = true;
                addBreak(new TraceBreak(TraceBreakReasonEnum.DEPTH_LIMIT, TraceNetwork.itemOf(step)));
            }
            return false;
        }
        String stepId = String.valueOf(steps.size());
        steps.add(step.inTree(stepId, current, pendingOutput, pendingAttenuation));
        current = stepId;
        pendingOutput = null;
        pendingAttenuation = null;
        return true;
    }

    /** Registra a quebra marcada com a saída do primeiro splitter em que ela aconteceu. */
    private void addBreak(TraceBreak item) {
        breaks.add(new TraceBreak(item.reason(), item.at(), currentBranch));
    }

    private TraceBreak loopAt(FiberTerminationEntity termination) {
        return new TraceBreak(TraceBreakReasonEnum.LOOP, net.endItem(termination));
    }
}
