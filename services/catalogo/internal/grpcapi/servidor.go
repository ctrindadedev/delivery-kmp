package grpcapi

import (
	"context"
	"errors"
	"log/slog"

	"google.golang.org/grpc/codes"
	"google.golang.org/grpc/status"
	"google.golang.org/protobuf/types/known/timestamppb"

	catalogov1 "github.com/ctrindadedev/delivery-kmp/services/catalogo/gen/delivery/catalogo/v1"
	"github.com/ctrindadedev/delivery-kmp/services/catalogo/internal/cache"
)

type Cache interface {
	Obter(ctx context.Context, restauranteID string) (cache.Cardapio, error)
	Guardar(ctx context.Context, restauranteID string, itens []cache.Item) (cache.Cardapio, error)
	Invalidar(ctx context.Context, restauranteID string) (bool, error)
}

type Servidor struct {
	catalogov1.UnimplementedCatalogoServiceServer
	cache Cache
	log   *slog.Logger
}

func NovoServidor(c Cache, log *slog.Logger) *Servidor {
	return &Servidor{cache: c, log: log}
}

func (s *Servidor) ObterCardapio(ctx context.Context, req *catalogov1.ObterCardapioRequest) (*catalogov1.ObterCardapioResponse, error) {
	cardapio, err := s.cache.Obter(ctx, req.GetRestauranteId())
	if err != nil {
		return nil, s.paraStatus(ctx, err)
	}
	return &catalogov1.ObterCardapioResponse{Cardapio: paraCardapioProto(cardapio)}, nil
}

func (s *Servidor) GuardarCardapio(ctx context.Context, req *catalogov1.GuardarCardapioRequest) (*catalogov1.GuardarCardapioResponse, error) {
	if _, err := s.cache.Guardar(ctx, req.GetRestauranteId(), paraItens(req.GetItens())); err != nil {
		return nil, s.paraStatus(ctx, err)
	}
	return &catalogov1.GuardarCardapioResponse{}, nil
}

func (s *Servidor) InvalidarCardapio(ctx context.Context, req *catalogov1.InvalidarCardapioRequest) (*catalogov1.InvalidarCardapioResponse, error) {
	removido, err := s.cache.Invalidar(ctx, req.GetRestauranteId())
	if err != nil {
		return nil, s.paraStatus(ctx, err)
	}
	return &catalogov1.InvalidarCardapioResponse{Removido: removido}, nil
}

func (s *Servidor) paraStatus(ctx context.Context, err error) error {
	switch {
	case errors.Is(err, cache.ErrIDInvalido), errors.Is(err, cache.ErrItemInvalido):
		return status.Error(codes.InvalidArgument, err.Error())
	case errors.Is(err, cache.ErrNaoEncontrado):
		return status.Error(codes.NotFound, err.Error())
	case errors.Is(err, context.DeadlineExceeded):
		return status.Error(codes.DeadlineExceeded, "prazo da chamada esgotado")
	case errors.Is(err, context.Canceled):
		return status.Error(codes.Canceled, "chamada cancelada")
	default:
		s.log.ErrorContext(ctx, "erro inesperado no cache", slog.Any("erro", err))
		return status.Error(codes.Internal, "erro interno")
	}
}

func paraCardapioProto(c cache.Cardapio) *catalogov1.Cardapio {
	itens := make([]*catalogov1.ItemDoCardapio, 0, len(c.Itens))
	for _, item := range c.Itens {
		itens = append(itens, &catalogov1.ItemDoCardapio{
			Id:            item.ID,
			Nome:          item.Nome,
			Descricao:     item.Descricao,
			PrecoCentavos: item.PrecoCentavos,
			Disponivel:    item.Disponivel,
		})
	}
	return &catalogov1.Cardapio{
		RestauranteId: c.RestauranteID,
		Itens:         itens,
		GuardadoEm:    timestamppb.New(c.GuardadoEm),
	}
}

func paraItens(itens []*catalogov1.ItemDoCardapio) []cache.Item {
	resultado := make([]cache.Item, 0, len(itens))
	for _, item := range itens {
		resultado = append(resultado, cache.Item{
			ID:            item.GetId(),
			Nome:          item.GetNome(),
			Descricao:     item.GetDescricao(),
			PrecoCentavos: item.GetPrecoCentavos(),
			Disponivel:    item.GetDisponivel(),
		})
	}
	return resultado
}
