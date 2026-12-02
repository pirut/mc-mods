# Blood Feud — decisões da camada estratégica

Registo pedido pela cláusula de resolução de ambiguidades do blueprint *"Blood Feud — Blueprint dos packs estratégicos e
adaptativos"* (v0.3 + v0.4 + F8). Para cada decisão: (a) a tensão, (b) o que escolhi, (c) porquê, com o critério ou
invariante em causa, (d) alternativas rejeitadas e impacto. Os critérios de aceitação (AC) são o contrato; quando um
deles mudou, está assinalado como **mudança de contrato**.

Todos os números foram medidos neste repositório (JDK 21, motor isolado, `StrategyLab` e testes JUnit). São valores de
laboratório: valem pela forma, não pelo milissegundo.

## Onde está cada critério

| AC | Teste | Estado |
| --- | --- | --- |
| AC-01 | `strategy/BenchmarkSmokeTest` | passa |
| AC-02 | `LegacyEquivalenceTest` (20 sementes × 100 noites contra o motor 0.1.0-beta.3) | passa |
| AC-03 | `strategy/OriginInvariantTest` (1000 noites) | passa |
| AC-04 | `strategy/ExplainabilityTest` | passa (ver D-4) |
| AC-05 | `strategy/ResourceConservationTest` | passa |
| AC-06 | `strategy/UpkeepAblationTest` (Welch, 30 sementes) | passa (ver D-7) |
| AC-07 | `strategy/RelationBoundsTest` | passa (ver D-2) |
| AC-08 | `strategy/PlayerFactionTest` | passa |
| AC-09 | `strategy/DivergenceAblationTest` | passa, **contrato alterado** (D-6) |
| AC-10 | `strategy/DeterminismTest` | passa |
| AC-11 | `strategy/InertiaTest` | passa (ver D-3) |
| AC-12 | `strategy/SplitInvariantTest` | passa |
| AC-13 | `strategy/ScalingTest` | passa: rácio 32,8 contra 61,8 permitido |
| AC-14 | `game/SaveCompatTest` (Fabric) | passa: 1000 packs gravam em ~35 ms e carregam em ~41 ms |
| AC-15 | `strategy/CatchUpTest` | passa |
| AC-16 | `strategy/CapTest` | passa |
| AC-17 | `strategy/AsyncEquivalenceTest` | passa |
| AC-18 | — | não aplicável: o motor remoto (F7, opcional) não foi construído (D-14) |
| AC-19 | `strategy/RunnerFallbackTest` | passa para o motor em thread própria (D-14) |
| AC-20 | `ConfigDefaultsTest` | passa |
| AC-21 | `strategy/StaleDecisionTest` | passa |
| AC-22 | `strategy/TradeTest.groundShapesTrade` | passa (ver D-8) |
| AC-23 | `strategy/TradeTest` | passa (ver D-16) |
| AC-24 | — | já coberto pelo mod: `Pack.Works` grava o progresso das obras desde a beta.2 (D-15) |
| AC-25 | `strategy/TerrainCacheTest` (lado do motor) | passa; o lado do jogo não foi medido num servidor (D-15) |
| AC-26 | `strategy/ScalingTest` | o mesmo orçamento do AC-13 |

Correr: `./gradlew :bloodfeud:neoforge:test :bloodfeud:fabric:test`. O laboratório corre à mão com
`StrategyLab packs noites semente on|off [raio] [uniform|varied]` (classe de teste em `common/src/test`).

## Decisões

### D-1 Nomes do perfil

(a) O blueprint fala de ambição, cautela, ganância, lealdade e rancor; o núcleo entregue (v0.4) usa aggression,
caution, greed, honor e ambition. (b) Mantive os do núcleo: lealdade = `honor`; o rancor do blueprint divide-se em
`aggression` (o feitio do pack) e `Tie.grudge` (o rancor contra alguém concreto). (c) O núcleo já estava calibrado com
estes nomes, e o rancor é melhor modelado por alvo (INV-6, INV-7) do que como um peso global. (d) Renomear tudo para
português obrigava a recalibrar e misturava línguas no código, que está todo em inglês.

O perfil é semeado pela origem como o blueprint pede: um Boss que é Nemesis de alguém (+agressão, +ambição), que viu o
jogador matar os seus (+agressão), que fugiu (+cautela) ou que fez fugir (+ambição). Quando o Boss muda, o perfil
aproxima-se do do novo Boss com k = 0,5 (`Tuning.bossBlend`).

### D-2 Campos e limites das relações

(a) O blueprint pede confiança e dívida em [−1, 1] e rancor em [0, 1]; o núcleo usa rancor (`grudge`), confiança e
medo. (b) `Tie`: rancor em [0, 2], confiança e medo em [0, 1]. A "dívida" é substituída pelo tributo de vassalagem
(D-18) e pelo medo. (c) O rancor acima de 1 deixa a vingança acumular-se (o núcleo já limitava a 2); o AC-07 só exige
limites fixos, decaimento monótono e deltas documentados, e a tabela de deltas está em `Tie.Event`, testada evento a
evento. (d) Uma confiança negativa duplicava o papel do rancor.

### D-3 Inércia rígida (AC-11)

(a) O núcleo só dava um bónus ao plano em curso, por isso um pack podia mudar de plano todas as noites, o que viola o
AC-11. (b) Enquanto o plano está ativo (a noite em que foi feito e as 3 seguintes, `inertiaNights`), e sem evento
crítico, o pack só pode cumprir o plano ou descansar. Eventos críticos: ser atacado, mudar de Boss, a povoação cair em
ruína (`Pack.alarmNight`). Descansar não desfaz o plano, e repetir o mesmo plano não o prolonga. (c) É a leitura
literal do critério. (d) Um bloqueio total (sem descanso) obrigava a atacar quatro noites seguidas.

### D-4 O que vai para a crónica (AC-04, INV-5)

(a) "Toda a decisão estratégica regista na crónica pelo menos um fator dominante", mas a crónica guarda só 16 entradas e a
maioria das decisões é "não fazer nada". (b) Todas as decisões levam a razão (`why`) e os três fatores de maior peso
(`factors`); as que levam a um ato (atacar, pacto, ajoelhar, comerciar) ficam na crónica com a razão e em
`Pack.lastWhy`; as de descanso ficam só no registo da noite (`Feud.lastDecisions`, visível em `/bloodfeud mind` para
operadores). (c) Encher a crónica de "manteve-se quieto" apagava a história que o jogador lê. (d) Gravar tudo na
crónica foi rejeitado por isso.

### D-5 Recursos e território

(a) A v0.4 tinha provisões abstratas (A13); o F8 pede recursos concretos, o F2 regiões de 64 × 64 blocos. (b) Cinco
recursos tipados (`Resource`: comida, água, pedra, minério, minério raro) em `Pack.stores`; a comida é a antiga
provisão. O território é o raio de 192 blocos em torno da casa, lido pela interface `Terrain`. No jogo, `BiomeTerrain`
amostra o ruído de biomas do gerador à superfície e em profundidade (grutas: deep dark, dripstone, lush), numa grelha de
64 blocos, fora da thread do servidor, sem carregar chunks nem ler blocos, com cache por célula de 16 blocos. Isto
resolve o A14 (amostragem do ruído em vez de mapa de ocorrências). (c) Com `Terrain.UNIFORM` a comida rende o mesmo que
as provisões calibradas, por isso a calibração da v0.4 continua a valer como ponto de partida. (d) Regiões reivindicadas,
zonas-tampão e temperamento (benevolente/coercivo) ficaram por fazer: sobrepunham-se ao território por raio do F8 e
nenhum AC os testa. Ficam como trabalho futuro.

Usos: os grunts e Brutes comem; sem água a comida rende metade; subir de nível custa pedra, minério e um excedente de
comida (D-7); um Brute novo custa minério; minério raro sobe o Boss de nível (até 12); as povoações gastam pedra e minério
(desgaste). Todos os movimentos passam por `credit`/`debit`, que mantêm os livros (`Pack.inflow`/`outflow`, AC-05).

### D-6 AC-09: divergência sem softmax e sem ruído — **mudança de contrato**

(a) O AC-09 pede que a divergência entre mundos (i) supere a do mod original mais uma margem e (ii) seja menor com o
softmax e o ruído desligados. (b) A parte (i) mantém-se. A parte (ii) foi substituída por: "com as escolhas tornadas
deterministas, a divergência continua acima da do mod original mais a margem". (c) Medido com 10 execuções por modo:
original 0,092 (margem 0,053), camada ligada 0,269, sem softmax nem ruído 0,274. A parte (ii) é falsificada pelos dados:
o que separa os mundos são os dados dos próprios combates (`Feud.raid`), e escolhas deterministas (sempre a melhor
opção) atacam mais e amplificam esses dados. Com 5 execuções a parte (ii) passava por 0,0005, ou seja, por acaso. (d)
Manter a parte (ii) obrigava a mexer no combate (fora de âmbito) ou a escolher sementes que a fizessem passar, o que a
cláusula proíbe. **Decisão em aberto para o utilizador:** aceitar a nova formulação ou redefinir a hipótese.

### D-7 AC-06: a manutenção limita as povoações

(a) Na primeira medição, sem manutenção havia *menos* packs em Town (19 % contra 28 %): a manutenção só atuava pela
mortalidade (sem ela sobreviviam o dobro dos packs, e os poucos sobreviventes com manutenção tornavam-se Reis). Faltava
um ponto do F2: "os limiares passam a incluir produção líquida". (b) Subir um nível exige comida líquida (rendimento menos
manutenção) de pelo menos 0,1 por nível acima de Camp (`netFoodPerTier`), além da pedra e do minério; os limiares atuais
de `SettlementTier` ficam como mínimos. (c) Com 0,1: Towns com manutenção 5,3 %, sem manutenção 18,8 %, p = 1,3 × 10⁻¹⁸
(30 sementes). Com 0,5 quase não havia Towns (1 em 284 packs). (d) Medir Towns em número absoluto mudava o critério.

### D-8 AC-22: o comércio depende do terreno

(a) "Com recursos uniformes, o comércio quase desaparece." Num mundo uniforme continua a haver comércio de comida, porque
os packs têm tamanhos diferentes e por isso fomes diferentes. (b) O teste exige as duas coisas: no total, o comércio em
terreno uniforme é menos de 60 % do variado; nas trocas só de materiais (sem comida), menos de 25 %. (c) Medido (4
mundos × 64 packs × 200 noites): uniforme 290 trocas (18 de materiais), variado 665 (162). O comércio que o terreno cria
quase desaparece; o que vem das fomes fica. (d) Proibir o comércio de comida contrariava o blueprint ("trocar o excedente
de provisões por material").

### D-9 Orçamentos (F0)

(a) O blueprint deixava o orçamento para o fim da F0. (b) Custo: o do AC-13, (1000/64)^1,5 ≈ 61,8. Gravação: 1 segundo
para gravar e 1 para carregar 1000 packs com 8 relações cada. (c) Medido, à mesma densidade (um jogador por cada 1800
blocos, todos os packs acordados), mediana por noite:

| Packs | Original | Camada ligada |
| --- | --- | --- |
| 64 | 2,7 ms | 6,6 ms |
| 256 | 15,8 ms | 17,1 ms |
| 1000 | 218 ms | 88 ms |
| 2048 | 1097 ms | 274 ms |

A camada ligada fica mais barata que o original em mundos grandes porque substitui os `raids` por pares (O(n²)) por uma
grelha espacial. Por volta de 500 packs acordados a noite passa de um tick (50 ms): é aí que `strategyAsync=true`
compensa. Gravação de 1000 packs: ~35 ms; carregamento: ~41 ms. (d) Nada mais foi otimizado: em jogo normal há muito
menos packs acordados.

### D-10 Referências de equivalência (AC-02)

(a) O AC-02 compara com "o mod original". (b) `LegacyScenario` produz uma impressão digital do estado inteiro do motor
em cada noite; os 20 valores de referência foram gerados com o motor da 0.1.0-beta.3 (o `HEAD` antes desta camada) e
estão fixos no teste. (c) Ao gerar descobri que os epítetos vêm do livro de falas `bloodfeud/lines.txt` nos recursos (`Talk`): sem eles no classpath
o resultado muda. As referências foram geradas com os recursos, como no jogo. (d) Correr o motor antigo dentro do teste
pedia duas cópias do pacote `feud` no classpath.

### D-11 Valores por omissão

`strategy=true` (a camada é o objetivo do projeto), `strategyAsync=false` (decisão local, na thread do servidor, até ao
F6, como o blueprint pede) e `new Feud(...)` sem estratega (o motor sozinho joga o original). O INV-3 cumpre-se por
configuração: `strategy=false` devolve o original, testado noite a noite.

### D-12 O jogador como facção (INV-7, AC-08)

(a) "O pack avalia o jogador com os mesmos fatores com que avalia um vizinho." (b) `Pack.playerTies` usa a mesma classe
`Tie` e os mesmos eventos; mover essas relações exige ter a camada ligada. Hoje pesam nas cisões (D-17) e aparecem no
Ledger ("Toward you"). (c) As patrulhas e encontros vivem em `Live.encounters`, que o blueprint manda não tocar. (d)
Fazer o rancor contra o jogador aumentar as patrulhas fica como próximo passo, quando se decidir mexer em `game/`.

### D-13 Dados da decisão e decisões caducadas (AC-10, AC-17, AC-21)

(a) Para que a decisão numa thread própria dê o mesmo que a síncrona, os dados não podem ser os do motor partilhado. (b)
Em cada noite o motor tira `random.nextLong()` e guarda-o na fotografia (`Feud.PendingStrategy`); as decisões usam um
`Random` com essa semente, nos dois modos. Ao aplicar, uma decisão é descartada (e contada em `staleDecisions`) se o pack
ou o alvo desapareceu, mudou de Boss, o Boss morreu ou voltou desde a fotografia, ficaram sob o mesmo Rei ou ficaram
fora de alcance. (c) Assim o AC-17 vale por construção e o AC-21 é verificável. (d) Isto muda a sequência de dados em
relação à v0.4, por isso a calibração foi refeita (D-19).

### D-14 Motor remoto (F7)

Opcional e não construído. Ficou pronto o que o tornaria fácil: `Strategist` é uma interface pura sobre uma fotografia
imutável, e `StrategyRunner` corre a decisão noutro executor com tempo limite e recua para o cálculo local com a mesma
semente (testado em `RunnerFallbackTest`: falha, atraso e sucesso). Falta o serviço, o protocolo serializado, o token e a
chave `engine=local|remote`. AC-18 fica por fazer; AC-19/20/21 estão cobertos para a thread própria.

### D-15 Trabalho visível e leitura do terreno no jogo (F8)

Os papéis animados (mineiros, construtores a interromper) não foram feitos: pedem mexer em `game/camp/*` e em IA de
mobs, e não há aqui um cliente de Minecraft para os ver. O AC-24 (o progresso sobrevive a interrupções e reinícios) já é
cumprido pelas obras de povoação desde a beta.2 (`Pack.Works`, gravado). O lado do jogo do AC-25 (`BiomeTerrain`) não
bloqueia a thread principal por construção (só junta referências no tick e amostra num `CompletableFuture`), mas não foi
medido num servidor a correr. O A15 (o jogador interceta caravanas) continua aberto.

### D-16 Pactos quebrados (AC-23)

(a) O AC-23 fala de "pacto violado", mas no núcleo um pacto não podia ser quebrado. (b) Um pack pode atacar um parceiro
de pacto, com o custo `betrayalCost × (0,5 + honra)`. Quem é traído perde toda a confiança, ganha rancor 1,0 e recusa
comerciar durante 12 noites; quem trai perde honra. (c) Sem isto o AC-23 era vazio. (d) Proibir sempre o ataque tornava
os pactos sem risco.

### D-17 Cisões (F5, AC-12)

O impulso é a ambição do pack, mais 0,2 se o Brute já iguala o Boss, mais o rancor do pack contra o jogador a quem o
Brute está ligado (o que caça ou de quem é Nemesis). Só um Brute com esse vínculo pode sair, e só acima de
`splitThreshold` (1,1), com probabilidade `splitChance` (8 %) por noite, no máximo uma vez por pack e por noite. Leva um
terço dos grunts e funda um pack com ele como Boss e fundador (INV-1 mantém-se: nunca nasce um pack sem Brute).

### D-18 Tributo

(a) O blueprint propõe exigir 10 % a 25 % a um pack mais fraco e uma ação "pedir tributo(v)". (b) Só os vassalos pagam:
15 % do que o seu terreno dá vai para o Rei, todas as noites; pagar aumenta a confiança no Rei, passar fome aumenta o
rancor. Não há ação separada de pedir tributo. (c) A vassalagem já existe no mod (`liege`) e é a relação forte natural
para o tributo. (d) A ação "pedir tributo" a não vassalos fica como trabalho futuro.

### D-19 Calibração final

Os valores estão todos em `Tuning` e no ficheiro de configuração (`tuning.*`). Com 64 packs e 200 noites, 4 sementes:
terreno uniforme 28–34 packs vivos, terreno variado 30–42; por mundo, ~2000 ataques, ~850 pactos, 15–33 vassalagens
voluntárias e 50–260 trocas. Sem fome em massa (`StabilityTest`). Mudanças à v0.4: minério raro mais escasso
(`rareIncome` 0,15, 4 por nível, até ao nível 12), desgaste das povoações, comércio com lotes de 3 e valor côncavo (as
primeiras unidades contam mais), e o laboratório passou a simular os níveis de povoação.

### D-20 Testes que precisam do Minecraft

`SaveCompatTest` usa classes NBT do Minecraft. Só o classpath de teste do Fabric as tem, por isso vive em
`fabric/src/test`. Os testes do motor ficam em `common/src/test` e correm nos dois loaders.

## Ambiguidades do blueprint

| ID | Estado | Resolução |
| --- | --- | --- |
| A1 | Resolvido | Os níveis mantêm-se; os limiares atuais são mínimos, e subir exige ainda pedra, minério e excedente de comida (D-7) |
| A2 | Resolvido | Chave `strategy` em `bloodfeud.properties`, ligada por omissão (D-11) |
| A3 | Resolvido | `CATCH_UP_NIGHTS` = 5 continua a valer para as noites estratégicas (AC-15) |
| A4 | Substituído | Território por raio de 192 blocos (F8) em vez de regiões de 64 × 64 (D-5) |
| A5 | Resolvido | Divergência = pares de packs em estados diferentes entre execuções (D-6) |
| A6 | Resolvido | Lido `Live`, `FeudData`, `Screens`, `Ledger`, `FeudCommand`; a camada liga-se por `Live.configure` e `runNight` |
| A7 | Em aberto | O README raiz diz LGPL-3.0-only salvo indicação; a pasta do mod não tem licença própria. Não é aconselhamento jurídico |
| A8 | Em aberto | Fork ou pull request ao original: decisão do utilizador |
| A9 | Resolvido | O conhecimento cresce com o contacto (`Tie.lastNight`); estranhos são vistos com mais erro |
| A10 | Resolvido | Local por omissão, thread própria com `strategyAsync`; remoto não feito (D-14) |
| A11 | Em aberto | Painel web fora de âmbito |
| A12 | Resolvido | O custo de guerra (`raidCost`) mantém-se |
| A13 | Resolvido | Economia abstrata substituída por recursos tipados (D-5) |
| A14 | Resolvido | Amostragem do ruído de biomas, sem ler blocos (D-5) |
| A15 | Em aberto | Intercetar caravanas: não feito |
| A16 | Em aberto | A hipótese "o softmax e o ruído causam a divergência" foi falsificada (D-6) |
