import java.util.HashMap;
import java.util.Map;
import modelos.Pedido;
import modelos.ResultadoColeta;
import modelos.ResultadoPagamento;
import modelos.ResultadoPedido;
import sistemas.EstoqueService;
import sistemas.FreteService;
import sistemas.NotificacaoService;
import sistemas.PagamentoService;


public class PedidoFacade {

    private final EstoqueService estoque = new EstoqueService();
    private final PagamentoService  pagamento = new PagamentoService();
    private final FreteService frete = new FreteService();
    private final NotificacaoService notificacao = new NotificacaoService();

    private final Map<String, String> registroPedidos = new HashMap<>();
   
    public ResultadoPedido finalizarPedido(Pedido pedido) {

        
        if (!pagamento.validarCartao(pedido.dadosCartao)) {
            return falha("Cartao invalido. Verifique os dados e tente novamente.");
        }

        
        if (!estoque.verificarDisponibilidade(pedido.produtoId, pedido.quantidade)) {
            return falha("Produto sem estoque suficiente para a quantidade solicitada.");
        }

        
        double valorFrete = frete.calcularFrete(pedido.cep, pedido.peso);
        double valorTotal = pedido.valor + valorFrete;
        ResultadoPagamento resultadoPag = pagamento.processarCobranca(valorTotal, pedido.dadosCartao);

        if (!resultadoPag.sucesso) {
            return falha("Pagamento recusado. Verifique o limite do cartao ou use outro meio de pagamento.");
        }

        
        estoque.reservarItens(pedido.produtoId, pedido.quantidade);

        
        ResultadoColeta coleta = frete.agendarColeta(pedido.cep, resultadoPag.transacaoId);

        String msgEmail = String.format(
            "Seu pedido foi confirmado! Transaçao: %s | Prazo de entrega: %s",
            resultadoPag.transacaoId, coleta.prazo
        );

        notificacao.enviarEmail(pedido.email, msgEmail);
        notificacao.enviarSMS(pedido.telefone,
            "Pedido confirmado. Codigo de coleta: " + coleta.codigo);

        
        ResultadoPedido resultado = new ResultadoPedido(true,
            String.format("Pedido finalizado! Frete: R$ %.2f | Total cobrado: R$ %.2f",
                valorFrete, valorTotal)
        );
        resultado.transacaoId  = resultadoPag.transacaoId;
        resultado.codigoColeta = coleta.codigo;
        resultado.prazoEntrega = coleta.prazo;

        registroPedidos.put(resultadoPag.transacaoId, montarResumoStatus(resultado));

        return resultado;
    }
    
    public ResultadoPedido cancelarPedido(String produtoId, int quantidade, String transacaoId, String email, String telefone) {

        if (transacaoId == null || transacaoId.isBlank()) {
            return falha("ID de transaçao invalido para cancelamento.");
        }

        if (!registroPedidos.containsKey(transacaoId)) {
            return falha("Transaçao nao encontrada: " + transacaoId);
        }
        
        System.out.println("[Pagamento] Estornando transaçao " + transacaoId);

        
        System.out.println("[Estoque] Liberando " + quantidade + "x produto " + produtoId);

        
        String msgCancel = "Pedido " + transacaoId + " cancelado. Estorno em até 5 dias uteis.";
        notificacao.enviarEmail(email, msgCancel);
        notificacao.enviarSMS(telefone, msgCancel);

        registroPedidos.put(transacaoId, "CANCELADO");

        ResultadoPedido resultado = new ResultadoPedido(true,
            "Pedido cancelado com sucesso. Transaçao: " + transacaoId);
        resultado.transacaoId = transacaoId;
        return resultado;
    }
    
    public String consultarStatus(String transacaoId) {
        if (transacaoId == null || transacaoId.isBlank()) {
            return "ID de transaçao invalido.";
        }
        String status = registroPedidos.get(transacaoId);
        return (status != null) ? status : "Transaçao nao encontrada: " + transacaoId;
    }

    private ResultadoPedido falha(String motivo) {
        System.out.println("[Facade] Pedido nao finalizado: " + motivo);
        return new ResultadoPedido(false, motivo);
    }

    private String montarResumoStatus(ResultadoPedido r) {
        return String.format("CONFIRMADO | Transaçao: %s | Coleta: %s | Prazo: %s",
            r.transacaoId, r.codigoColeta, r.prazoEntrega);
    }
}
