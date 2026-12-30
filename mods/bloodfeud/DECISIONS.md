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
| AC-24 | GameTest `FeudGameTests.worksSurviveLosingTheCrewAndARestart` (Fabric) e `tools/bridge` cenário `restart` | passa nos dois, incluindo um reinício real do servidor (D-25) |
| AC-25 | `strategy/TerrainCacheTest` (motor) e `tools/bridge` cenário `terrain` (jogo) | passa nos dois (D-23) |
| AC-26 | `strategy/ScalingTest` | o mesmo orçamento do AC-13 |
| AC-27 | `strategy/MinersTest` (conservação e uma noite de atraso) | passa (WORK.md, D-38) |
| AC-28 | `strategy/MinersTest.digsWhatItLacks` | passa |
| AC-29 | GameTest `FeudGameTests.minersDigCarryHomeAndDropWhatTheyCarry` (Fabric) | passa: nenhum bloco muda em 81 × 81 |
| AC-30 | o mesmo GameTest e `tools/bridge` cenário `mine` | passa nos dois (D-40) |
| AC-31 | o mesmo GameTest e o cenário `mine`, com um reinício real | passa nos dois (D-40) |
| AC-32 | `tools/bridge` cenário `mine` | passa: p95 da parte do mod 1,37 ms com 20 packs a minerar (D-41, D-42) |
| AC-33 | GameTest `FeudGameTests.minersGoFarWhenNothingIsNear` (Fabric) | passa: rocha só a 64 blocos (D-42) |
| AC-34 | `territory/TerritoryTest` | passa: redondo em terreno plano, segue o vale com uma serra, não atravessa um rio fechado (D-45) |
| AC-35 | `territory/TerritoryTest` | passa: o mais forte fica com mais terra, o enfraquecido perde bordas, fronteira estável 100 noites |
| AC-36 | `territory/TerritoryTest` | passa: um só dono por célula, tudo ligado a casa, mesma história dá o mesmo mapa |
| AC-37 | `territory/FeudTerritoryTest` e cenário `territory` | passa: 66 a 69 ms por noite com 1000 clãs; p95 do mod 0,27 a 0,51 ms entre noites num servidor real |
| AC-38 | cenário `territory` (reinício real) e `SaveCompatTest` | passa: o território de cada clã igual depois de parar e arrancar |
| AC-39 | GameTest `bordersAreMarkedAndUnmarked` e cenário `territory` | passa nos dois (D-45) |
| AC-40 | `territory/GroundTest` | passa: terra rica na fronteira atrai incursões (0,071 contra 0,015 sem o fator) |
| AC-41 | `WorksitesTest`, `SaveCompatTest`, `WorksCalibrationTest` | passa: a madeira conserva-se como os outros recursos; gravada; trocas sobem de 24 para 74 com a madeira (D-47) |
| AC-42 | `WorksitesTest` | passa: com fome em terra fértil, quinta; sem madeira junto à floresta, serração; nunca onde não havia espaço; mesma semente, mesmas escolhas |
| AC-43 | `WorksitesTest` | passa: rendimento pela aptidão, estado e rebanho; o stock chega à casa na noite seguinte; conservação com roubos |
| AC-44 | GameTest `worksitesAreBuiltAndMended` e cenário `sites` | passa: 7 obras de pé em terreno real, iguais depois de um reinício real (D-48) |
| AC-45 | GameTest `workersWorkTheLand` e cenário `sites` | passa: colheita e sementeira reais, árvores naturais abatidas com rebento, animais no pasto, cargas entregues (D-48) |
| AC-46 | GameTest `playersRobAndWreckWorksites` e `worksitesAreBuiltAndMended` | passa: colher uma cultura madura rouba, partir uma vedação estraga, os Brutos lembram-se; o estrago é visto e reparado |
| AC-47 | cenário `sites` | passa: p95 do mod 0,54 a 1,2 ms com obras, trabalhadores, marcos e mineiros; a parte das obras 0,17 a 0,37 ms (D-48) |
| AC-48 | `WorksCalibrationTest` | passa: 41 clãs, 7,2 capangas, nível 1,56 contra 35, 5,8 e 1,58 sem obras (D-47) |
| AC-49 | `CraftsTest`, `SaveCompatTest` | passa: vacas dão couro, ovelhas lã, porcos só mais comida; gravados |
| AC-50 | `CraftsTest` | passa: oficinas ao nível certo, a 3 chunks da povoação, nunca duas do mesmo tipo (torres à parte); mesma semente, mesmas escolhas |
| AC-51 | `CraftsTest` | passa: o celeiro sobe os limites; curtume e forja equipam só até onde as reservas e os capangas chegam; meio destruída não faz nada |
| AC-52 | `CraftsTest`, `LegacyEquivalenceTest` | passa: equipamento e torres tornam o clã mais forte; sem obras, a força e o motor antigo ficam iguais |
| AC-53 | GameTest `hallsStandAndGruntsWearTheirKit` e cenário `sites --tier outpost` | passa: 29 oficinas de pé em terreno real, iguais depois de um reinício real; guardas a trabalhar (D-50) |
| AC-54 | GameTest `hallsStandAndGruntsWearTheirKit` | passa: um capanga de um clã equipado sai com armadura de couro e arma de ferro |
| AC-55 | `WorksCalibrationTest` | passa: 42 clãs, 7,8 capangas, nível 1,40 contra 35, 5,8 e 1,58 sem obras; 1,8 oficinas e 2 capangas armados por clã (D-50) |
| AC-56 | `CaravanTest` | passa: a taxa fica entre o que cada lado aceita, o mais ganancioso leva a melhor parte, nunca se paga mais do que se tem, sem acordo quando nenhum preço serve |
| AC-57 | `CaravanTest`, `SaveCompatTest` | passa: os recursos conservam-se na ida, na entrega e na volta; roubo e caravana desfeita tiram só o que se perdeu; uma caravana de cada vez; a rota contorna o rio pelo vau |
| AC-58 | GameTest `caravansWalkAndCanBeRobbed` e cenário `trade` | passa: mulas com a carga nos baús, escolta a andar, roubo, escolta morta deixa as mulas; caravanas reais na estrada, uma de volta a casa, iguais depois de um reinício (D-52) |
| AC-59 | cenário `trade` | passa: p95 do mod 0,88 ms com caravanas na estrada (D-52) |
| AC-60 | `WorksCalibrationTest` | passa: 41 clãs, 8,1 capangas (no limite de 1,4 vezes), nível 1,40, 88 trocas (D-52) |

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
cláusula proíbe. **Aceite pelo utilizador** (2026-11-29): a nova formulação é o contrato do AC-09.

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
medido num servidor a correr (medido depois, com a ponte de testes: D-23 e D-25). O A15 (o jogador interceta caravanas) continua aberto.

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

## Ponte de testes no jogo (tools/bridge e GameTest)

Tudo o que se segue correu num contentor de nuvem Ubuntu (4 CPUs, JDK 21), não numa máquina Guix (D-28).

### D-21 Como a ponte fala com o servidor

(a) O pedido era um script que arrancasse o servidor do Fabric, aceitasse o EULA só na pasta de teste e mandasse
comandos "por RCON ou pela consola". (b) `tools/bridge/bridge.py`, só com a biblioteca padrão do Python, fala RCON. O
servidor é uma configuração de execução própria do Loom, `runBridge`, na pasta `fabric/run-bridge/` (ignorada pelo git),
com `-Dbloodfeud.bridge=true`. É só nessa pasta que o EULA é aceite e que o `server.properties` é escrito (modo offline,
RCON numa porta própria, palavra-passe aleatória). (c) A RCON devolve a resposta de cada comando, coisa que a consola só
dá misturada com o registo. Uma pasta própria não toca na `run-server/` que já se usa para jogar em desenvolvimento.
`runServer` foi rejeitado por partilhar essa pasta. (d) Um processo Gradle por servidor (`--no-daemon`), para a
paragem e o kill apanharem o processo certo.

### D-22 Comandos `/bloodfeud bridge` e vigias

(a) Num servidor sem jogadores, nenhum pack acorda (é preciso um jogador a 2000 blocos), e `/bloodfeud mind`, `rise` e
`camp` exigem um jogador. (b) Há uma árvore de comandos `/bloodfeud bridge …` que só é registada quando a JVM arranca com
`-Dbloodfeud.bridge=true`; um servidor normal nunca a tem. Os "vigias" (`watch x z`) entram na lista de posições de
jogadores da noite; `pack` e `camp` criam packs e obras por coordenadas; `minds` mostra o que `/bloodfeud mind` mostraria
para cada pack, e `sight watchers` usa o ponto de substituição de testes do `CampBuilder` (`Sight`) para que uma obra
perto de um vigia conte como vista. As noites avançam com `/time add 24000` e não com `/time set`, para o relógio nunca
andar para trás (o mod trata isso como um recuo). (c) Assim o motor e o `game/` correm como com um jogador, sem mexer no
`feud/`. (d) O bot (Fase 3) seria um jogador verdadeiro, mas dá mais peças a manter para o que estas fases mediram (D-27).
`/bloodfeud mind` pela consola responde "A player is required": está registado em `*-mind-from-console.txt`.

### D-23 AC-25 no jogo: critério, medição e uma correção

(a) O AC-25 diz que ler o terreno "nunca bloqueia o tick principal (medido)", mas não dá um limiar. (b) Contam-se, no
`BiomeTerrain`, as leituras que correram na thread do servidor e o tempo de cada chamada a `yields` (relógio, CPU da
própria thread e se houve GC durante a chamada). O critério passa se nenhuma leitura correr na thread do servidor e se no
máximo uma chamada (a primeira da vida do servidor) a ocupar 1 ms ou mais, e nenhuma 50 ms. (c) Na primeira medição, 60
packs a ler de uma vez deram 0 leituras na thread do servidor, mas 2 ou 3 chamadas lentas, até 8,6 ms, sem GC e com até
2,2 ms de CPU. A causa era o pool comum do Java: a primeira submissão custava ~3,9 ms (arranque do pool), as seguintes
~0,3 ms enquanto o pool criava threads, e três leitores ao mesmo tempo tiravam núcleos à thread do servidor numa máquina
de 4 CPUs. Mudança no `game/` (não no motor): uma única thread de leitura dedicada, arrancada quando o primeiro mundo
carrega. Depois disso, em três execuções seguidas: 1 chamada de 1,6 a 2,2 ms (a primeira) e as outras 119 somam 1 a 2
ms; as 60 leituras custam 94 a 136 ms no total, todas fora da thread do servidor. (d) Exigir 0 chamadas acima de 1 ms
falharia sempre por causa do aquecimento; aquecer a thread mais cedo só o desloca para o arranque.

### D-24 O tempo de tick do jogo não inclui o mod

(a) Ao medir, o tick máximo (50,7 ms) saiu menor do que a noite (64,9 ms). (b) No bytecode do 1.21.1 o
`MinecraftServer.tickServer` grava o tempo do tick antes do `return`, e o fim de tick do Fabric (`END_SERVER_TICK`, onde
o Pirut Lib chama o mod) corre depois. O tempo de tick do jogo, e por isso o `/tick query`, deixa de fora todo o trabalho
do mod no fim do tick. A ponte soma o tempo registado pelo jogo e o do `Live.tick` do mod nesse tick. (c) Com a soma, o
tick máximo bate certo com a noite (70,5 contra 69,4 ms). (d) Medir só com as ferramentas do jogo esconderia o custo do
mod.

### D-25 AC-24: obras vistas e fora de vista, e o reinício real

(a) O AC-24 pede que o progresso de uma obra sobreviva a interrupções e a reinícios. Num servidor sem ninguém a ver, o
`CampBuilder` constrói a obra "fora de vista" (até 400 passos por tick, sem equipa): um acampamento ficou pronto em menos
de 90 s, mesmo com `campBlocksPerMinute=6`, e a meio dela não há nada para interromper. (b) Os dois testes põem a obra
"à vista", com o ponto de substituição `Sight` do próprio `CampBuilder`. No GameTest, o subagente descobriu ainda que uma
equipa só anda onde as entidades fazem tick: o vigia do teste força o carregamento de 5 × 5 chunks à volta do sítio. Os
passos adiados só se põem quando ninguém está a ver (é de propósito), por isso os vigias desviam o olhar quando todos os
passos à vista estão feitos. (c) GameTest (3 execuções seguidas a passar): a equipa chega ao passo 1312, perde 2
construtores no 1317 de 1593; outra equipa leva a obra ao 1321; gravar, descartar e voltar a carregar deixa-a no 1321; a
obra retoma ("picked up building its camp at 82%") e termina. Reinício real do processo (cenário `restart`): a obra
estava no passo 532 de 1593 antes do `stop`, e no 532 depois do arranque; retomou e chegou a 1593/1593. Na primeira
execução não acabou porque os vigias nunca desviavam o olhar (corrigido no cenário). Na execução corrigida: 532 antes e
532 depois do reinício, e o acampamento ficou pronto 787 s depois (`builtTier=1`, sem `works`). Os vigias da ponte não
carregam chunks, por isso aqui a obra avançou ao ritmo da equipa mas sem mobs (`placed=0` antes do `stop`): a perda da
equipa só está coberta pelo GameTest. (d) Fazer a obra fora de vista mais lenta mudaria o comportamento do mod, que não estava em
causa.

### D-26 Outros resultados medidos no jogo (não são critérios)

- **Custo da noite.** Com 60 packs acordados, a primeira noite custou 65 a 78 ms (acima de um tick de 50 ms) e as
  seguintes 13 a 34 ms. O laboratório previa ~7 ms para 64 packs: no jogo a noite custa 2 a 10 vezes mais (a primeira
  noite inclui o aquecimento do JIT).
- **Ticks lentos fora da noite.** Na janela sem leituras de terreno e com a noite a custar 13 ms, houve ticks de 52 a 87
  ms, com o mod a gastar no máximo 13 ms neles: o resto é trabalho do próprio jogo. Hipótese não verificada: carregar e
  gerar chunks para as procuras de sítio de dezenas de packs ao mesmo tempo.
- **Cenário base** (12 packs, 10 noites, mesma semente): com a estratégia ligada, 12 packs, 157 grunts, 11 Camps e 1
  Outpost, 17 ataques, 16 pactos e 2 trocas; desligada, 13 packs, 89 grunts, 1 Camp, 8 Outposts e 4 Towns (sem custo de
  materiais, sobem de nível depressa). O jogo usa `new Random()`, por isso estes números não se repetem entre execuções.
- **Sítios para obras.** Em 6 pontos à volta do spawn da semente 20261129, só 3 tinham chão para um acampamento, e
  nenhum tinha para uma Town (as procuras ficam à espera de vez e falham). Fica como dado, não como defeito.

### D-27 Fase 3 (bot observador)

Não foi feita. As fases 1 e 2 cobriram o que estava por medir (o AC-24, o AC-25 e o comportamento das noites no jogo)
com vigias e o ponto `Sight`. O que um bot traria e a ponte não tem: um jogador verdadeiro, com a sua distância de
simulação, encontros, patrulhas e a equipa a trabalhar à frente dele. Faz sentido quando se começar o trabalho visível
(mineiros e construtores animados).

### D-28 Ambiente

O utilizador trabalha em Guix System, mas esta sessão corre num contentor de nuvem Ubuntu. `tools/bridge/bridge` usa
`guix shell -m tools/bridge/manifest.scm` quando encontra o `guix` e o `python3` do sistema quando não. Aqui só o segundo
caminho correu; o manifesto e o caminho Guix não foram testados. O servidor corre sem janela (`nogui`) e não precisa de
bibliotecas gráficas.

## Sala de guerra em Clojure — prova de viabilidade C0

O utilizador propôs uma IA simbólica em Clojure para generais e líderes, e pediu primeiro um teste de viabilidade e de
desempenho. Nada disto é ainda uma funcionalidade do mod: é a prova, com uma doutrina de teste (`TACTICS.md`).

### D-29 Âmbito e portões do C0

(a) O utilizador não fixou os portões de desempenho. (b) Valores iniciais, a rever por ele:
- **C0.1** — o runtime do Clojure e um namespace compilado AOT carregam dentro do mod, nos dois loaders, a partir do jar
  final instalado num servidor real, sem compilar Clojure durante o jogo.
- **C0.2** (motor puro) — com 50 líderes e 1000 mobs, a doutrina em Clojure gasta menos de 100 ms de CPU por ronda
  (general e todos os líderes, numa só thread) e o p95 por líder fica abaixo de 5 ms; regista-se também o rácio
  Clojure/Java, sem portão.
- **C0.3** (em jogo) — com 300 ou mais mobs comandados, a parte do mod na thread do servidor fica abaixo de 5 ms por tick
  e as decisões chegam antes de passar o segundo para que foram tomadas; regista-se também onde o próprio jogo deixa de
  aguentar.
(c) O orçamento de um tick é 50 ms; 5 ms deixa 90 % ao jogo. (d) Portões mais apertados sem números do jogo seriam
arbitrários; o utilizador pode mudá-los quando vir os resultados.

Ferramentas: doutrina em `TACTICS.md`; contrato `feud/tactics/Commander` e `Field`; referência Java
`DoctrineCommander`; IA simbólica `common/src/main/clojure/bloodfeud/tactics/doctrine.clj`; banco de ensaio
`TacticsLab`; em jogo, `ArmyTest` e o cenário `army` da ponte; servidores reais com `tools/bridge/bridge prod-check
fabric|neoforge`. O Clojure (1.12.6, com spec.alpha e core.specs.alpha) é compilado AOT por `clojure.gradle` e vai
dentro do jar (`include` no Fabric, `jarJar` no NeoForge).

### D-30 Arrancar o Clojure no NeoForge

(a) Para o Clojure encontrar os namespaces do mod, a thread tem de usar o *class loader* do mod como *context class
loader*. (b) Arranque em duas fases (`ClojureRuntime`): o runtime arranca com o class loader do próprio Clojure, e as
chamadas seguintes usam o do mod. (c) Medido num servidor NeoForge real: arrancar com o class loader do mod falha
(`ExceptionInInitializerError`; o `clojure.core` não encontra `clojure/version.properties`, porque o jar do Clojure fica
noutra camada de módulos e os recursos dele não se veem a partir do mod). Com as duas fases, passa nos dois loaders. No
Fabric tudo está num só class loader e não muda nada. (d) Pôr o Clojure fora do jar (como mod à parte) obrigaria quem
joga a instalar mais um ficheiro.

Também medido nos dois servidores reais: arrancar o runtime custa 390 a 660 ms, uma vez por JVM; carregar o namespace
cerca de 10 ms; cada chamada depois disso, menos de 1 ms. O arranque tem de acontecer fora da thread do servidor (no
teste em jogo acontece na thread da sala de guerra). O RCON do NeoForge fecha uma ligação reaproveitada; a ponte abre uma
por comando.

**Licença (por confirmar, não é aconselhamento jurídico):** o Clojure é distribuído sob a EPL-1.0, e o repositório é
LGPL-3.0/GPL-3.0. A EPL-1.0 é conhecida por ser incompatível com a GPL. Antes de publicar uma versão com o Clojure dentro
do jar, é preciso confirmar se essa combinação pode ser distribuída.

### D-31 Executar ordens: um orçamento para pedir caminhos

(a) No C0.3, a primeira versão aplicava cada ordem com `getNavigation().moveTo(...)` assim que as decisões chegavam. O
Minecraft calcula o caminho (A*) nessa chamada, na thread do servidor: com 600 mobs a parte do mod chegou a 671 ms
num tick. (b) As ordens entram numa fila; cada tick pede caminhos até gastar 2 ms; uma ordem para menos de 3 blocos de
onde o mob já vai não pede caminho nenhum. (c) A parte do mod no pior tick desceu para 4–21 ms em terreno real e para
4,6–11 ms em terreno plano. (d) Pedir todos os caminhos de uma vez congela o servidor; espalhá-los pelos ticks atrasa
as ordens de alguns mobs uma fração de segundo, o que um combate aguenta.

### D-32 Resultados do C0 (medidos aqui, num contentor Ubuntu de 4 CPUs)

- **C0.1 — PASSA.** Servidores reais de Fabric e NeoForge com o jar final: o Clojure 1.12.6 arranca, os namespaces
  compilados AOT carregam e a regra simbólica dispara. Arranque do runtime: 387 a 673 ms, uma vez; carregar um
  namespace: ~10 ms; cada chamada depois disso: menos de 1 ms. No NeoForge só passou depois da correção do D-30.
- **C0.2 — PASSA.** Java e Clojure dão exatamente as mesmas decisões (mais de 1 milhão de ordens comparadas, diferença
  máxima 0,0). Com 50 líderes e 1000 mobs, o Clojure gasta 0,20 a 0,28 ms de CPU por ronda e o p95 por líder fica nos
  microssegundos. Em todos os tamanhos, até 100 bandos e 2000 mobs, fica abaixo de 0,5 ms por ronda. O Clojure custa
  1,7 a 3,9 vezes o Java em CPU e 2,3 a 5 vezes em memória alocada: com estes números, não pesa.
- **C0.3 — FALHA no portão como foi escrito (pior tick do mod abaixo de 5 ms).** Mundo plano, bandos de 20, 20 s por
  modo:

  | mobs | sem sala de guerra: tick p50 / p95 | com sala de guerra: tick p50 / p95 | mod p50 / p95 / pior | decidir (média) |
  | --- | --- | --- | --- | --- |
  | 300 | 5,9 / 9,8 ms | 7,9–8,4 / 11,3–11,5 ms | 2,0–2,5 / 3,5–3,7 / 4,6–5,2 ms | 1,2 ms |
  | 600 | 11,2 / 15,8 ms | 14,2–14,4 / 20,0–20,4 ms | 2,5 / 3,9 / 9,9–10,9 ms | 0,8–1,1 ms |

  O p95 da parte do mod cumpre os 5 ms; os picos acima vêm de um único cálculo de caminho do Minecraft que ultrapassa o
  orçamento de 2 ms, e não da IA, que decide em ~1 ms fora da thread do servidor. O que mais pesa é o próprio jogo: 600
  mobs parados já custam 11 ms por tick. Mudar o portão para o p95, ou fazer caminhos mais curtos (pontos intermédios,
  limite de nós) até o pior tick caber em 5 ms, é decisão do utilizador; o portão não foi mudado.
- **Por verificar:** em terreno real com água, perderam-se mobs (de 300 para 92) durante o teste. A hipótese é que os
  husks submersos se convertem em zombies (a entidade original desaparece); no mundo plano não se perdeu nenhum.

### D-33 O jar do Fabric não remapeava as classes do Clojure

(a) No PC do utilizador (Guix), `prod-check fabric` falhou no `remapJar` do Loom: `ArrayIndexOutOfBoundsException:
Index -1 out of bounds for length 2` em `tinyremapper.AsmClassRemapper$AsmMethodRemapper.processLocals`. Reproduzido
aqui depois de uma compilação limpa: o `prod-check` anterior tinha passado antes de a doutrina entrar na compilação AOT,
e depois disso só tinham corrido os testes, que não geram o jar remapeado. O erro era nosso, não do ambiente dele. (b)
Depois da compilação AOT, `clojure.gradle` retira das classes do Clojure só as tabelas de variáveis locais (com ASM
9.7.1); os números de linha ficam. (c) O tiny-remapper não aguenta as tabelas de variáveis locais que o Clojure escreve
para a doutrina; essas classes não usam nada do Minecraft, por isso não há nada nelas a remapear, e os nomes de
variáveis locais só servem a depuradores. Depois disso, os dois jars compilam de raiz e passam no `prod-check`. (d) Pôr
as classes do Clojure num jar aninhado à parte evitava o remapeamento, mas obrigava a mais uma peça de build por loader.

O `prod-check` passou também a verificar a doutrina verdadeira dentro do jar (o Clojure e o Java dão os mesmos 6 planos
e 72 ordens numa pequena batalha), e não só a sonda; e a ponte passou a encontrar sozinha o JDK (com `javac`) quando o
`JAVA_HOME` aponta para um Java sem compilador, como no Guix fora do `guix shell`.

Resultados do C0.3 no PC do utilizador (mundo plano, 4 threads de líderes): com 300 mobs, parte do mod p50 2,1–2,5 ms,
p95 3,3–3,9 ms e pior 4,4–4,8 ms; com 600 mobs, p95 3,7 ms e pior 7,5–9,5 ms; 600 mobs parados custam ao jogo 9,2 ms
por tick (p50). Mesma conclusão que no D-32: o portão falha no pior tick e cumpre-se no p95.

### D-34 Portão do C0.3 aceite; licença adiada

(a) O C0.3 falhava o portão do D-29 no pior tick (até 9,5 a 10,9 ms com 600 mobs) e cumpria-o no p95 (3,7 a 3,9 ms).
(b) **Decisão do utilizador (2026-12-01):** o portão do C0.3 passa a ser o p95 da parte do mod abaixo de 5 ms por
tick, com o pior tick registado ao lado. Com esse portão, o C0.3 **passa** nas duas máquinas (D-32, D-33), e o C0
fica completo: C0.1, C0.2 e C0.3 passam. O cenário `army` da ponte avalia o portão novo. (c) Os picos vêm de cálculos
de caminho do Minecraft, não da IA; encurtá-los fica como melhoria da camada de execução, se vier a ser preciso.

**Licença — adiada pelo utilizador**, que não pensa publicar por agora; quer, mais à frente, um dialeto de Lisp
compatível com LGPL/GPL. O que foi visto (fontes públicas; não é aconselhamento jurídico):
- **Clojure:** EPL-1.0, que a FSF lista como incompatível com a GPL. A EPL-2.0 permite uma licença secundária
  compatível, mas o Clojure continua em EPL-1.0.
- **Kawa** (Scheme na JVM): o núcleo é X11/MIT (fora o JEmacs e o código BRL, que não entram por omissão). A MIT é
  compatível com LGPL/GPL. Compila para bytecode da JVM antes de correr, como o AOT do Clojure.
- **ABCL** (Common Lisp na JVM): GPL com a exceção Classpath (a mesma família do Java), que permite ligá-lo a módulos
  independentes sem que o conjunto caia na GPL; alterações ao próprio ABCL ficam GPL. Mais pesado de arrancar.
O código da sala de guerra fala com o resto do mod só pelo contrato `Commander`/`Field`, e o `CommanderEquivalenceTest`
exige as mesmas decisões que a referência em Java: trocar de dialeto seria reescrever `doctrine.clj` e repetir o C0.1 e o
C0.2 com o novo runtime. Fica aberto como A17.

### D-35 Trocar o Clojure pelo Kawa e repetir o C0

(a) O utilizador quer a IA simbólica num dialeto de Lisp cuja licença seja compatível com LGPL/GPL, e preferiu trocar já,
antes de construir mais em cima do Clojure (EPL-1.0, A17). (b) **Kawa 3.1.1** (Scheme na JVM, núcleo X11/MIT), compilado
antes do jogo para classes Java normais (`kawa.gradle`, `kawa.repl -C`). A doutrina simbólica passa a ser a classe
`bloodfeud.tactics.KawaDoctrine`, de `common/src/main/kawa/bloodfeud/tactics/doctrine.scm`, carregada por nome
(`SymbolicCommander`, `LispRuntime`); a sonda é `KawaProbe` (`/bloodfeud bridge lisp`). O Clojure saiu do código, do
build e dos jars; D-30 e D-33 ficam como história (o passo que retira as tabelas de variáveis locais mantém-se para as
classes do Kawa). O C0 repete-se inteiro com o Kawa, com os mesmos portões (D-29, D-34). (c) O contrato
`Commander`/`Field`, a referência em Java e o teste de equivalência não mudam, por isso a troca só toca na IA
simbólica. (d) Manter o Clojure e resolver a licença depois obrigaria a refazer tudo mais tarde, como o utilizador
apontou; o ABCL também é compatível, mas é mais pesado.

**Proveniência do Kawa.** A GNU distribui o Kawa 3.1.1 em `ftp.gnu.org/pub/gnu/kawa/kawa-3.1.1.zip`, assinado. A
assinatura foi verificada com o porta-chaves oficial da GNU (`gnu-keyring.gpg`): "Good signature from Per Bothner",
chave `B6CE08389509C79596B4FE46A53CBE55D269E756`, de 16-01-2020. O `lib/kawa.jar` desse zip é byte a byte igual ao
artefacto `com.github.arvyy:kawa:3.1.1` do Maven Central (republicação por terceiros): SHA-1
`d4db8e9a7b4714fd5a4b77a0a23085d317bfaa27`, SHA-256 `6eb9507cdf2e3f15cfbfd74693027e7fb270285f8b32ce3a97290866a2746e70`. O
build usa o artefacto do Maven Central e recusa-o se o SHA-256 for outro (`verifyKawa`). O jar padrão não traz o JEmacs
nem o BRL (as partes com outra licença); o aviso da licença MIT vai em `META-INF/LICENSE-kawa.txt`.

Primeiras medidas (servidores reais com o jar final): a classe compilada carrega em ~5 ms; a primeira chamada leva 128 ms
(Fabric) a 165 ms (NeoForge), o Kawa a iniciar o seu ambiente Scheme; as seguintes, ~0,1 ms. O Clojure precisava de 390
a 920 ms para arrancar.

### D-36 No NeoForge, as classes do Kawa vão dentro do jar do mod, sem o META-INF do Kawa

(a) Com o jar do Kawa embutido (`jarJar`), o servidor NeoForge real nem arrancava: o carregador de módulos rejeita o
ficheiro `META-INF/services/javax.script.ScriptEngineFactory` do Kawa (a linha "kawa.standard.SchemeScriptEngineFactory
#Scheme" não é um identificador Java; o Java aceita o comentário, o NeoForge não). (b) No NeoForge, as classes do Kawa
entram no próprio jar do mod, sem o `META-INF` do Kawa; no Fabric o jar do Kawa continua embutido tal como está (o Fabric
não lê esse ficheiro). (c) Esse serviço só serve para usar o Kawa como motor de `javax.script`, que o mod não usa. Com
isto, o servidor NeoForge arranca e a sonda do Kawa corre. (d) Publicar uma cópia corrigida do jar do Kawa como
dependência obrigava a um repositório local de artefactos só para isto. Risco aceite: se outro mod trouxer também as
classes do Kawa no seu jar, os pacotes `gnu.*`/`kawa.*` repetem-se no NeoForge.

### D-37 Resultados do C0 com o Kawa (contentor Ubuntu de 4 CPUs)

- **C0.1 — PASSA** nos dois servidores reais (Fabric e NeoForge) com o jar final. As classes compiladas do Kawa
  carregam em 5 a 9 ms; a primeira chamada leva 161 a 209 ms (o Kawa a iniciar o seu ambiente Scheme, uma vez por
  servidor, a fazer fora da thread do servidor); as seguintes, ~0,1 ms. A doutrina verdadeira dentro do jar dá os mesmos
  6 planos e 72 ordens que a referência em Java.
- **C0.2 — PASSA.** A doutrina simbólica em Kawa (regras como dados em S-expressions, um motor de factos e a primeira
  regra que se cumpre dispara) dá exatamente as mesmas decisões que o Java: 5000 campos aleatórios, 840 905 ordens, e
  173 600 ordens nos tamanhos do banco de ensaio, diferença máxima 0,00. O teste de equivalência passou a exigir
  igualdade exata dos pontos (antes tolerava 1e-9, o que deixava passar versões estragadas que só mexem nos últimos bits;
  o subagente mostrou-o com duas cópias estragadas). Com 50 líderes e 1000 mobs, o Kawa gasta 0,41 a 0,48 ms de CPU por
  ronda (limite 100 ms) e o p95 por líder fica nos microssegundos. Custa 3 a 7 vezes o Java (o Clojure custava 2 a 4):
  o protocolo de chamada de closures do Kawa e os factos em caixas, não reflexão (verificado no bytecode; o build compila
  com os avisos do Kawa tratados como erros).
- **C0.3 — PASSA** (portão do D-34: p95 da parte do mod abaixo de 5 ms, com 300 ou mais mobs). Mundo plano, bandos de 20:
  com 300 mobs o Kawa fica em p50 2,3 ms, p95 3,9 ms e pior 5,3 ms; com 600, p50 2,6 ms, p95 3,9 ms e pior 5,5 ms; decidir
  custa 1,1 a 1,3 ms de média fora da thread do servidor. Os ticks totais e os picos são os mesmos que com o Java e com o
  Clojure: o peso está no próprio jogo e nos caminhos, não no dialeto.

No PC do utilizador (Guix, OpenJDK 21.0.2, 16 núcleos), em 2026-12-01, tudo passou também:
- **C0.1:** `prod-check` PASSA em Fabric e NeoForge, `doctrine same=true`; a primeira chamada leva 85 a 114 ms.
- **C0.2:** PASSA, com 0,58 ms por ronda com 50 líderes e 1000 mobs. A diferença para o Java é maior do que aqui (17
  vezes, contra 5): o Java fica em 0,03 ms nessa máquina e o custo do Kawa cresce com o número de unidades (1,2 ms com
  2000). Em valor absoluto continua muito abaixo do portão; se a doutrina real crescer muito, a otimização óbvia é gerar
  código direto para as tabelas de regras (macros) em vez de closures.
- **C0.3:** PASSA, com p95 da parte do mod de 3,6 a 3,9 ms e pior tick de 6,2 a 7,7 ms; 600 mobs parados custam 8,6 ms
  por tick (p50).

O C0 está completo com o Kawa, que fica como fundação da sala de guerra.

## Trabalho visível — mineiros (WORK.md)

### D-38 Mineiros que se veem, sem mexer no terreno, com carga que se pode roubar

(a) O F8 pede papéis visíveis: a estratégia decide *o quê*, os mobs fazem-no à vista, o progresso fica no pack e
interromper tem consequências. Havia quatro tensões:
1. **Os construtores já existiam.** O D-15 dizia que os construtores animados "não foram feitos", e isso estava errado:
   desde a beta.2 (upstream #32) uma equipa do pack anda até cada sítio e põe o bloco; matá-la para a obra e o progresso
   fica gravado (`Pack.Works`, AC-24). O D-15 fica como estava, corrigido por esta entrada. O que faltava eram os
   mineiros.
2. **"Não tocar" em `game/camp/*`** (tabela "Onde modificar" do blueprint) contra trabalho visível que lá vive.
3. **Escavar a sério ou só animar**, e **o que acontece quando o jogador interfere**: decisões de jogo, perguntadas ao
   utilizador. Escolheu **só animação** e **roubar a carga**.
4. **Ligar a extração visível à economia abstrata sem a duplicar**, com o mesmo resultado para um pack que ninguém vê.

(b) O que escolhi:
- Os mineiros vivem num ficheiro novo, `game/Miners.java`. De `game/camp/*` só uso o que já era público (`Sight`,
  `seenByPlayer`, `safeToStand`, `outfitCrew`); não alterei nenhuma linha lá.
- **A face.** No motor, a pedra, o minério e o minério raro que o terreno dá numa noite vão para `Pack.face` e não
  diretamente para as reservas. Os mineiros levam-nos para casa às cargas (`Feud.dig`, `delivered`); o que ninguém
  levou entra nas reservas no início da noite seguinte. Morrer perde a carga (`loadLost`, e o jogo deixa-a cair: 8
  pedregulhos por unidade de pedra, 2 ferros brutos por unidade de minério, 1 diamante por unidade de minério raro);
  sair sem morrer devolve-a à face (`loadBack`). Os mineiros escavam o que falta mais ao pack (`digFor`) e a mente do
  pack diz o quê e porquê.
- **Animação só.** Rachas que crescem no bloco, o braço a bater e o som do bloco; nenhum bloco é tirado nem trocado. A
  face tem de ser pedra ou minério natural com um lado livre onde um mob caiba; sem minério à mão, escavam pedra também
  para o minério (um veio por trás da rocha).
- **Qualquer morte deixa cair a carga**, não só a morte por um jogador: é a regra mais simples de ver, e uma carga
  perdida para um creeper também é uma perda real.
- **Nenhum mineiro sobrevive a um reinício.** Ao gravar, as cargas somam-se à face; o mob gravado no chunk é descartado
  ao carregar (é um grunt que o `Live` já não conhece, a regra que já existia). O pack volta a mandar mineiros.
- **Procura de faces:** um anel de colunas entre 8 e 40 blocos de casa, da mais perto para a mais longe, no máximo 8
  colunas por tick para todos os packs juntos, 2 de cada vez por pack, à vez; cada coluna lê 16 blocos a partir da
  superfície, só em chunks carregados.

(c) Porquê: as contas ficam no motor puro (INV-2), testadas sem Minecraft (AC-27, AC-28). Os campos novos são
opcionais e um mundo antigo carrega com a face vazia (INV-8). Com a estratégia desligada não há face nem mineiros
(INV-3). Para um pack que ninguém vê, a economia é a mesma com uma noite de atraso na pedra e no minério. Corri os
testes existentes depois da mudança, sem alterar nenhum, e todos passaram (AC-05, AC-22, o laboratório e a equivalência
com o motor antigo incluídos). A mudança em `feud/` é a funcionalidade pedida, não a correção de um erro; a regra "não
mexer no motor salvo erro" era da tarefa da ponte.

(d) Alternativas rejeitadas:
- Dar rendimento extra aos packs que estão a ser vistos: enriquecia os packs perto do jogador e mudava o equilíbrio.
- Mineiros como teatro, sem consequências: contraria o F8 ("interromper tem consequências reais").
- Tirar a carga das reservas quando o mineiro sai: seria fingir que ele a escavou.
- Gravar os mineiros e as cargas por mob: mais estado frágil, e os construtores também são recontratados.
- Escavar a sério: o utilizador preferiu não mudar o terreno.

O A15 fica resolvido em parte: o jogador pode roubar minério aos mineiros. Intercetar caravanas continua por fazer.

### D-39 Os mobs do Blood Feud não mudam de forma

(a) O utilizador viu num jogo um Brute zombie afundar-se e virar zombie afogado: o afogado ficou com o título do
Brute, e o Brute voltou "ao normal", como zombie. O motivo está no jogo: um zombie (ou husk, ou zombie aldeão) que
fica 30 s com os olhos debaixo de água começa a converter-se e, 15 s depois, o jogo põe um mob **novo** no lugar dele.
O nome passa para o novo, mas as marcas do Blood Feud não passam. O mod perdia a entidade do Brute, dava-o por
desaparecido ao fim de 10 s, e como o Brute continuava vivo nos dados voltava a pô-lo no mundo como zombie. O mesmo
acontecia aos grunts e, na neve fofa, aos esqueletos (que viram strays). O mod original tem o mesmo defeito. Era a
hipótese que deixei no C0.3 para os mobs perdidos na água (D-34).
(b) Os Brutes e os grunts não começam a conversão: uma mixin em `Zombie.startUnderWaterConversion` e outra em
`Skeleton.startFreezeConversion` cancelam-na para os mobs com as marcas do Blood Feud (`KeepForm`). Os mobs selvagens
convertem-se como sempre.
(c) É o que o mod já faz aos piglins (`setImmuneToZombification`). Testado no GameTest `packZombiesDontDrown`: na mesma
piscina, um zombie selvagem vira afogado (ao fim de 331 ticks) e o do pack continua o mesmo. Nos jars finais dos dois
carregadores, o `prod-check` chama `/bloodfeud bridge form`, que pede a conversão a um zombie e a um esqueleto do pack e
a dois selvagens: em 2026-12-01 passou nos dois servidores reais (Fabric e NeoForge, jars finais), com o zombie e o
esqueleto do pack a recusar a conversão e os selvagens a começá-la.
(d) Alternativa rejeitada: deixar converter e passar a identidade do Brute para o mob novo (um Brute afogado). Pede
reaplicar atributos, efeitos e o registo do mod a uma entidade nova a meio do jogo, em dois carregadores com eventos
diferentes (o Fabric nem permite cancelar). Fica como ideia, se o utilizador quiser Brutes que mudam com o sítio.
É a primeira mixin do Blood Feud (configuração `bloodfeud.mixins.json`, ligada no `fabric.mod.json` e no
`neoforge.mods.toml`). A classe que a mixin chama não pode estar no pacote das mixins: o primeiro GameTest apanhou-o
(o Mixin recusa e o jogo rebentaria no primeiro zombie do pack dentro de água).

### D-40 Resultados dos mineiros num servidor real (contentor Ubuntu de 4 CPUs)

Cenário `mine` da ponte (2026-12-01, semente 20261129): 20 acampamentos à volta do spawn, uma noite para encher as
faces, um vigia em cada um.
- **Mineiros:** 27 fora ao mesmo tempo, em 13 dos 20 packs (os outros 7 não tinham face ao alcance, ou ainda não a
  tinham encontrado); 10 cargas entregues no minuto medido.
- **AC-32 — PASSA:** p95 da parte do mod 3,97 ms (portão de 5 ms, o do C0.3), p50 0,73 ms, pior tick do mod 21,7 ms;
  no máximo 8 colunas lidas num tick, 10 824 no total. Fica perto do portão. Não medi quanto disto é dos mineiros e
  quanto é do resto do mod (obras, vigias, noites); se crescer, é a primeira coisa a medir. O tick do servidor inteiro
  ficou em 28 ms (p50), quase tudo do próprio jogo: 20 zonas de 7 × 7 chunks carregadas à força.
- **AC-30 — PASSA:** um mineiro morto com 0,277 de carga; o pack passou de 10,5862 para 10,3096 (−0,2766, o
  arredondamento da linha) e mais nenhum mudou.
- **AC-31 — PASSA:** depois de parar e arrancar o servidor, os 20 packs tinham exatamente o mesmo (reservas + face +
  cargas), e 9 mineiros voltaram a sair no primeiro minuto (27 antes da paragem).
- **Três defeitos do cenário, corrigidos antes deste resultado, nenhum dos mineiros:** (1) `bridge camp` cria uma obra
  como `/bloodfeud camp`, que conta com um jogador para ter o chão carregado; sem ninguém, ficava parada para sempre:
  o cenário passa a carregar o chão com `/forceload`. (2) Os vigias só iam para o sítio depois da noite, por isso os
  packs dormiam e as faces ficavam vazias: na primeira execução nenhum mineiro saiu, e os veredictos "passavam" sem
  nada medido; agora falham quando não há mineiros a trabalhar ou um mineiro carregado para matar. (3) `/forceload` em
  chão novo gera os chunks na thread do servidor, e num deles o tick passou de 60 s e o vigilante do Minecraft fechou o
  servidor: o servidor deste cenário corre sem vigilante (`max-tick-time=-1`). Só a preparação é afetada, a medição
  vem depois.
- Muitos sítios dos anéis à volta do spawn não têm chão para um acampamento ("no surface there"); o cenário tenta mais
  sítios até ter os 20.

### D-41 O custo dos mineiros: medido, encontrado e cortado

(a) Com 20 packs a minerar, o p95 da parte do mod era 3,97 a 4,21 ms, perto do portão de 5 ms (D-40), e não se sabia
de quem era. (b) Medi de duas formas no mesmo mundo (cenário `mine`, 20 acampamentos): a parte do mod dividida em cada
tick (mineiros, construtor, resto: linha `parts` de `bridge perf`, e os tempos internos dos mineiros em `bridge mine`)
e uma janela igual com os mineiros desligados (`bridge mine off`).

| Medição (ms) | p50 | p95 | pior |
| --- | --- | --- | --- |
| Mod, mineiros ligados (antes) | 0,69 | 4,21 | 16,0 |
| Mod, mineiros desligados | 0,015 | 0,059 | 0,25 |
| Só os mineiros (antes) | 0,68 | 4,60 | 16,0 |
| Mod, mineiros ligados (depois) | 0,53 | 1,54 | 3,1 |
| Só os mineiros (depois) | 0,50 | 1,52 | 3,0 |

Quase tudo era dos mineiros; o construtor e o resto custam centésimas. Dentro dos mineiros havia duas causas:
- **A procura de faces** (0,58 ms por tick em média, até 15,8 ms): para cada bloco de pedra de uma coluna, e debaixo da
  terra quase todos o são, testava logo se um mob cabia ao lado, o que lê dezenas de blocos. Agora testa primeiro se
  há um lado aberto (4 leituras). Depois: 0,09 ms em média, no máximo 0,34 ms.
- **Os caminhos** (o trabalho dos mineiros chegava a 11 ms num tick): cada mineiro pedia um caminho novo a cada
  segundo, mesmo depois de um falhado, e o A* corre na thread do servidor (o mesmo custo do C0.3, D-34). Agora há no
  máximo 2 pedidos de caminho por tick para todos, e quem falha 3 vezes desiste dessa face (ou, a caminho de casa,
  entrega). Depois: no máximo 2,9 ms.

(c) O portão do C0.3 fica com folga (1,54 contra 5 ms), o que deixa espaço para os mineiros irem mais longe. Os
mineiros entregaram mais no mesmo minuto (19 cargas contra 10 a 13): menos caminhos falhados repetidos. (d) Rejeitado:
tirar a procura de faces da thread do servidor. Lê blocos do mundo, o que fora da thread do servidor não é seguro, e
com o teste barato já custa menos de 0,1 ms.

### D-42 Mineiros que vão longe, e a vez na procura

(a) O utilizador pediu que os packs sem rocha perto mandassem mineiros mais longe: no D-40 só 13 dos 20 packs tinham
mineiros. (b) A procura passou a ter duas partes: todas as colunas de 8 a 40 blocos de casa e, depois, uma em cada 3
(em cada sentido) de 40 a 96 blocos; uma face de minério longe só ganha a uma face de rocha perto se não houver nenhuma
perto. Os tempos de caminhada crescem com a distância (WORK.md, AC-33). E a procura deixou de dar a mesma vez a todos:
os packs sem face nenhuma leem primeiro, os outros ficam com o resto do orçamento (os mesmos 8 colunas por tick).
(c) O cenário com o código de ir longe mostrou a causa verdadeira: os 7 packs sem mineiros não estavam longe de rocha,
estavam à espera de vez. Os packs que já tinham faces continuavam a procurar minério raro (raro, e a lista quase nunca
fica cheia), e a vez repartida por 20 dava a cada pack umas 540 colunas em todo o cenário, contra 4800 no anel de perto.
Com a prioridade, no mesmo mundo, **os 20 packs mandaram mineiros em 15 s**, todos com faces a menos de 40 blocos; p95
da parte do mod 1,37 ms, AC-30 e AC-31 passam outra vez. Ir longe só foi preciso no GameTest
`minersGoFarWhenNothingIsNear` (rocha só a 64 blocos: um mineiro saiu aos 722 ticks e o minério chegou a casa aos
2267): neste mundo real nenhum pack precisou. Fica provado num mundo plano, não ainda em terreno real.
(d) Rejeitado: subir o orçamento de colunas por tick. A causa era a vez, não o orçamento, e o custo da procura fica
igual (0,08 ms por tick em média).

## Tradução para português europeu (TRANSLATING.md)

### D-43 O mod fala a língua de cada jogador

(a) O utilizador joga em português e percebe mal o inglês do mod. O mod não tinha nenhum mecanismo de tradução: cerca
de 570 textos estavam escritos em inglês no código, as notícias e crónicas eram gravadas já em inglês, e os nomes
gerados ("Mossy Ravine") seguiam a gramática inglesa. Além disso, o mod funciona sem o cliente o ter instalado.
(b) O utilizador escolheu: cada jogador vê o mod na língua do seu jogo (com a opção `language=auto|en_us|pt_pt` para
fixar uma); "Pack" é **Clã** (Ninho para as aranhas, Sabá para as bruxas), "Brute" é **Bruto**, e os nomes de lugares
e epítetos também são traduzidos. Por isso:
- O texto é escrito **no servidor**, na língua de quem o lê, a partir de tabelas `chave=texto` (`bloodfeud/lang/`),
  com o inglês como reserva. Uma gramática pequena junta preposições e artigos ("do Clã da Ravina Musgosa").
- O motor guarda as notícias e as crónicas como **o que aconteceu** (`Msg`: uma chave e as palavras de então), não
  como texto; as crónicas antigas, em inglês, mostram-se como estavam.
- Os lugares e os epítetos continuam gravados em inglês e são postos na língua de quem lê: lugares a partir das duas
  palavras (com género e número), epítetos pela posição no ficheiro de falas (as listas de epítetos portuguesas têm
  exatamente as mesmas linhas, com masculino e feminino).
- O que todos veem igual (nome por cima de um Bruto, barra de Chefe, nome de arma ou de baú) segue a língua da maioria
  dos jogadores ligados. Os nomes de itens nas falas vão como nome traduzível do próprio jogo.
(c) Os 341 testes passam sem mudar nenhum, incluindo a equivalência com o motor antigo, que compara o texto inglês das
notícias: **o inglês ficou igual**. O `LangCoverageTest` garante que cada chave inglesa tem português e que cada nome
montado pelo jogo tem chave nas duas línguas. Num servidor real com `language=pt_pt` (cenário `lang`, 12 clãs, 4
noites), 137 linhas do que um jogador leria saíram em português sem nenhuma chave crua nem frase inglesa; os jars
finais de Fabric e NeoForge têm as tabelas (`prod-check`). As 886 linhas de falas e epítetos foram traduzidas por três
agentes em paralelo com o mesmo glossário; o código dos comandos, do livro e do ecrã do Livro por outros três.
(d) Rejeitado: traduzir com os ficheiros de língua do Minecraft (`Component.translatable`), que só funcionam com o mod
instalado no cliente; e traduzir o texto inglês por padrões depois de feito, que se partia a cada frase nova.
Ficam em inglês: os registos, as palavras dos comandos (`/bloodfeud packs`), a ponte de testes, os nomes próprios
inventados dos Brutos, a mensagem do próprio Minecraft "A player is required..." na consola, e o nome de um item
roubado antes desta versão (gravado em inglês; as falas que o referem esperam por um novo roubo).

## Território orgânico (TERRITORY.md)

### D-44 O território deixa de ser um círculo

(a) O utilizador quer territórios com forma física e orgânica, marcados bloco a bloco no mundo, que se expandam com
o poder do clã e sigam o terreno e os biomas, em vez do círculo à volta de casa (D-5, A4). Também quer que os
trabalhos por bioma (quintas, pescarias) vivam dentro desse território. (b) Escolhas do utilizador: a fronteira marca-se
com **marcos nas bordas** (postos pelos construtores); a célula de território é **um chunk** (16 × 16); quintas e
pescarias serão **construídas com blocos reais**; a ordem é **território, depois trabalhos por bioma, depois ofícios**,
e só então as Vendetas e a sala de guerra. O desenho e os critérios (AC-34 a AC-40) estão no TERRITORY.md.
(c) Um território que cresce pelo custo de atravessar o terreno dá formas que seguem vales, costas e cordilheiras, e
dá à geopolítica objetivos concretos (terra fértil, fronteiras naturais); o cálculo fica no motor puro e determinista,
fora da thread do servidor. (d) **Mudança de contrato** quando for feito: o raio de 192 blocos do D-5 é substituído
pelas células; o A4 muda outra vez. Alternativas rejeitadas: fronteira contínua de blocos (muitos blocos, mexe muito
no terreno) e território só no mapa (o utilizador quer vê-lo no mundo). Ainda não há código: começa pela fase T1.

### D-45 O território orgânico, feito e medido (T1 a T4)

(a) O D-44 fixou o desenho; esta entrada diz o que a construção mostrou. (b) e (c), por fase:
- **T1, o motor.** As células crescem a partir de casa pelo custo de atravessar (caminho mais curto), com influência =
  poder − custo + atração do que falta; um vizinho só tira uma célula com margem (15 % e +1). Primeiro resultado: em
  terreno plano saía um losango (irregularidade 1,59), porque os passos eram só em quatro direções; com as diagonais
  (custo √2, só entre células abertas) sai redondo. Custo com 1000 clãs acordados: 446 ms por noite com mapas e filas
  de objetos, 138 ms com arrays, **66 a 69 ms** guardando as distâncias de uma noite para a outra (a noite sem território
  custa 74 ms com 1000 clãs; o AC-26 mede a escala, e esta é linear).
- **T2, a terra.** Os rendimentos passam a vir das células (média do que dão × tamanho). A primeira afinação deixava a
  economia rica demais (68 clãs, 11,1 capangas, nível 2,4 contra 39, 4,2 e 1,38 sem território), porque o "aperto"
  deixou de cortar e o tamanho pesava pouco; com `células / 400` entre 0,25 e 1,2 ficou **34 clãs, 5,9 capangas, nível
  1,61**, incursões e pactos semelhantes, trocas a descer (11 contra 24). O fator "terra rica na fronteira" começou
  pequeno demais para mudar decisões (efeito 0,016 contra 0,031 sem ele, ruído); reescalado para o que a terra tem acima
  do comum e com o peso do ganho de uma incursão, dá **0,071 contra 0,015** em mais de mil incursões (AC-40).
- **Ler a terra num servidor real.** Pedir alturas ao gerador custava cerca de **11 ms por chunk**: em 12 noites
  leram-se 528 de 9 000 células, e os clãs ficavam presos (uma célula por ler conta como fechada). Lendo o ruído do
  clima que o próprio jogo usa (continentalidade, erosão, picos e vales) e as etiquetas do bioma, custa **28 µs**: 7 988
  chunks lidos em 222 ms, todos na primeira noite. As colinas pesavam como montanhas (metade do mapa "cara"); suavizadas.
  Em 12 clãs e 14 noites, 6 a 7 passam de 20 chunks (os maiores no limite de 4 por noite) com irregularidade de 1,32 a
  1,93; os pequenos tinham a casa dentro ou à beira de água, posta pelo cenário (no jogo um clã escolhe terra seca).
- **T3, os marcos.** Pilar e vedação da família com estandarte na cor do clã, em chão natural, nunca a menos de dois
  blocos de algo construído; registados e gravados, tirados quando a célula muda de dono. Num servidor real, procurar
  um sítio chegou a prender um tick **6,7 s**: ler blocos pelo `level` deixava o gestor de chunks correr, dentro da
  chamada, o trabalho dos 675 chunks forçados que se estavam a gerar. Lendo diretamente do chunk carregado
  (`getChunkNow`) o pior ficou em 16,6 ms, com 0 ms de CPU do mod (a thread à espera de vez nos 4 núcleos). Os marcos
  aparecem só em chão carregado: os jogadores carregam o chão à sua volta, por isso estão de pé antes de se verem; não se
  carrega chão para eles (mudança ao desenho, que dizia "fora de vista, como os acampamentos").
- **T4, ver.** O ecrã do Livro desenha os chunks de cada clã com a fronteira mais escura; entrar em terra de um clã
  diz de quem é na barra de ação (uma vez por minuto); as patrulhas encontram o jogador no território que o clã tem e os
  mineiros escavam só nele. Com `territory=false` tudo volta ao raio.
- **Primeiro teste do utilizador.** No seu mundo, o primeiro dia mostrava o círculo antigo (um clã sem células) e, depois
  de uma noite, só o chunk de casa: a terra à volta ainda não estava lida quando a noite a pediu, e depois só se cresce 4
  chunks por noite. Agora um clã com menos de 20 chunks assenta de dia, anel a anel, até 40 chunks, logo que a terra é
  lida (de 10 em 10 s perto de jogadores, poucas tentativas por clã). Num servidor real, antes de qualquer noite, os
  clãs tinham já 39 a 54 chunks (os que estavam em água, 1 a 9). O utilizador também teve de ligar a estratégia: está
  ligada por omissão, mas `/bloodfeud strategy off` grava `strategy=false` no ficheiro da instância, e o mod respeita-o.
(d) Rejeitado: ler alturas reais (rigoroso, mas 400 vezes mais caro); carregar chão para pôr marcos (o custo dos chunks
forçados foi o que prendeu o tick); recalcular distâncias todas as noites (o dobro do custo). Por fazer: o Mapa das
Vendetas (item) mostra só os estandartes, sem as manchas.

## Trabalhos por bioma (WORKSITES.md)

### D-46 Quintas, pastos, pescarias e lenhadores, com madeira como sexto recurso

(a) Depois do território, o utilizador quer que cada clã aproveite a terra que tem, com obras de blocos reais conforme
o bioma, para dar à geopolítica objetivos concretos (terra fértil, florestas, costas). (b) Escolhas do utilizador:
entram as **quatro obras** (quintas de cultivo, pastos com animais, pescarias, lenhadores); a **madeira é um recurso
novo** (sexto, acrescentado no fim para manter a ordem gravada), gasta em povoações e obras; os trabalhadores **mexem em
blocos reais, natureza incluída** (os agricultores colhem e voltam a semear; os lenhadores cortam árvores a sério e
plantam um rebento onde cada uma estava); os jogadores podem **roubar e destruir** (culturas, animais, barris; partir
blocos), e o clã perde o que a obra dá até a reparar e lembra-se. O desenho e os critérios (AC-41 a AC-48) estão no
WORKSITES.md. (c) As contas ficam no motor puro (INV-2): a obra tem um `stock`, como a frente dos mineiros, que os
trabalhadores levam para casa quando há quem veja e que chega à casa na noite seguinte quando não há; assim um clã que
ninguém vê fica com o mesmo, uma noite depois. Escolher onde e o quê é uma regra determinista do motor (o que falta
vezes o que o chunk serve), não uma ação do estratega: o estratega continua a decidir guerra, pactos e trocas, e passa
a trocar e saquear madeira. No jogo nada se constrói nem se corta em chão por carregar, e não se carrega chão para isso
(a lição do D-45); os lenhadores só cortam árvores naturais (troncos com folhas naturais, sobre terra, nada construído
a três blocos, no máximo 64 troncos) no chão do próprio clã, para nunca tocarem numa construção de um jogador.
(d) **Mudança de contrato:** o `Resource` passa a ter seis valores e os níveis de povoação custam madeira; a economia
volta a ser afinada no laboratório (AC-48). Alternativas rejeitadas: obras só no mapa (o utilizador quer blocos reais);
lenhadores só por animação (o utilizador escolheu mexer na natureza); obras como ação do estratega (mais lento de afinar
e sem ganho visível: a escolha da terra já é a parte interessante). Para depois: ofícios (o que se faz com madeira,
couro, lã), incursões vistas ao vivo (A18).

### D-47 O motor das obras, feito e afinado (W1)

(a) O D-46 fixou o desenho; esta entrada diz o que a fase W1 (motor) mostrou. (b) e (c):
- **A madeira só conta onde há obras.** Primeiro, a madeira pesava também sem território: sem obras, o único sítio
  onde se arranja é o chão, e o nível médio das povoações caiu de 1,37 para 1,19. Como o D-46 diz que sem território não
  há obras (INV-3), também não há gasto de madeira: com `territory=false` a economia é a de antes.
- **A comida das obras conta no excedente.** A comida das obras vai para o `stock` e só chega à casa na noite seguinte,
  por isso não entrava no excedente que subir de nível exige; os clãs alimentavam mais capangas mas não subiam (nível
  1,22 contra 1,58). Agora a comida que as obras deram conta no excedente da noite seguinte.
- **Afinação** (laboratório, 4 mundos × 48 clãs × 100 noites, com terra): sem obras, 35 clãs, 5,8 capangas, nível 1,58,
  993 incursões, 413 pactos, 24 trocas; com obras (quinta 0,8, pasto 0,7, pescaria 0,6 de comida e 0,3 de água,
  serração 2,0 de madeira, por noite e por aptidão), **41 clãs, 7,2 capangas, nível 1,56, 959 incursões, 407 pactos, 74
  trocas**, 1,63 obras por clã (quintas 0,51, pastos 0,20, pescarias 0,51, serrações 0,41). Com rendimentos o dobro
  destes, os capangas subiam 40 % e os clãs 40 %. As obras tornam os clãs mais fortes, como o utilizador pediu, sem
  mudar a guerra e a diplomacia; as trocas triplicam porque a madeira passa a ser trocada entre quem tem floresta e quem
  não tem (AC-41).
- **Custos.** Uma obra custa 3 de madeira e 1 de pedra; a serração não custa madeira (2 de comida e 1 de pedra), senão um
  clã sem madeira nunca a teria. Uma de cada vez; o máximo por nível é 1, 2, 4 e 6.
(d) Rejeitado: obras sem custo (o clã enchia o máximo logo nas primeiras noites); escolher sempre o mesmo tipo pelo que
falta (sem o fator 0,6 por cada obra do mesmo tipo, os pastos quase não apareciam, 0,02 por clã).

### D-48 As obras no mundo, medidas num servidor real (W2 a W4)

(a) O D-46 fixou o desenho e o D-47 o motor; esta entrada diz o que as fases do jogo mostraram. (b) e (c):
- **A altura do chunk.** Lida diretamente do chunk carregado, a altura do mapa de alturas já é a do bloco de cima (no
  nível é a do primeiro ar); eu subtraía mais um e todos os sítios eram recusados. Corrigido nas obras.
- **Chão por carregar.** Um sítio com chão à volta por carregar não conta como falhado: é tentado outra vez, até três
  voltas à chunk; antes, a procura ficava presa nesse sítio ou recomeçava para sempre sem nunca dar "sem espaço".
- **Terreno real.** No primeiro cenário (10 clãs, semente 20261129), quase todos os sítios para uma quinta ou um
  pasto de 9 × 9 tinham mais de um bloco de desnível: só 3 de 10 obras ficaram de pé. Agora o chão é nivelado até dois
  blocos (cortado por cima, cheio de terra por baixo, só onde não há nada sólido). Uma chunk sem espaço é trocada por
  outra na noite seguinte, como desenhado.
- **Pastos.** Feno, bebedouro e barril encostados à vedação deixavam os animais subir e saltar: 1 a 2 de 3 fugiam no
  teste. Agora ficam por dentro, e os animais só nascem quando a vedação está toda posta: nenhum fugiu.
- **Sobreposição.** Duas obras (de clãs diferentes, ou o cais de uma pescaria que entra na chunk ao lado) não ficam
  sobrepostas: um sítio perto de outra obra é recusado.
- **Pescarias.** Nos rios ganhavam quase sempre (aptidão 1,5, mais a falta de água); com 1,2 e metade do peso da água,
  o primeiro cenário passou de 7 pescarias e 3 serrações para quintas, pastos e pescarias conforme a terra.
- **Cenário `sites`** (servidor real, 10 acampamentos, 4 noites com um minuto de dia entre elas): 10 obras escolhidas,
  14 chunks sem espaço trocadas por outras, **7 obras de pé** (5 quintas de trigo e batata, 1 pescaria de bacalhau, 1
  pasto de ovelhas), iguais depois de parar e arrancar o servidor. Em 2 minutos à vista: 15 cargas entregues, 8
  lançamentos de cana, 6 animais nascidos; noutra volta, 5 árvores abatidas (42 troncos) e 5 rebentos plantados.
  **p95 do mod 0,54 ms**, a parte das obras e trabalhadores 0,17 ms (máximo 1,5 ms). As recusas de sítio mais comuns:
  sem margem para o cais (1153), desnível (515), algo construído perto (34).
- **Testes no jogo.** Quinta e pasto construídos, barril com o stock, estrago visto e reparado (14 vedações de volta);
  agricultor colhe e volta a semear, lenhador abate árvores naturais e planta o rebento, pasto com o seu rebanho; um
  jogador que colhe uma cultura madura rouba e um que parte a vedação estraga, e os Brutos lembram-se.
(d) Por fazer: as culturas acabadas de plantar levam dias de jogo a amadurecer, por isso no cenário os agricultores só
cuidaram das culturas, não colheram (a colheita está provada no teste, com culturas maduras). No NeoForge, os testes
unitários passam e o mixin usa os nomes do próprio jogo, mas só o Fabric foi corrido com um jogador a partir blocos.

## Ofícios (CRAFTS.md)

### D-49 Forja, celeiro, curtume e tear, e torres, com couro e lã

(a) Terceira parte antes das Vendetas e da sala de guerra: o que o clã faz com a terra e as reservas que tem.
(b) Escolhas do utilizador: entram os **quatro ofícios** (forja, celeiro e armazém, curtume e tecelagem, muralhas e
torres); **couro e lã são recursos novos** (sétimo e oitavo), dados pelos pastos; os ofícios constroem-se **como obras
no território**, perto da povoação, com blocos reais; os jogadores podem **roubá-los e destruí-los**, como as obras.
O desenho e os critérios (AC-49 a AC-55) estão no CRAFTS.md. (c) Os ofícios são obras de quatro tipos novos: herdam o
que as obras já sabem (construção, estado, roubo, estragos, reparação, mudança de dono, gravação), por isso o trabalho
novo é o que fazem. O efeito militar entra na força do clã (incursões) e vê-se nos capangas (o equipamento com que
saem), não em números escondidos. As "muralhas" ficam como torres de vigia em chunks junto à povoação: uma muralha à
volta do acampamento pediria mexer no construtor da povoação (código do dono), e o utilizador escolheu obras no
território. (d) Sem obras (território desligado), não há couro, lã nem ofícios, e a força dos clãs fica igual
(INV-3, teste de equivalência com o motor antigo). Rejeitado por agora: o ofício de cerco (máquinas para as
incursões), porque toca nos cercos do dono e nas Vendetas, que esperam a resposta dele (pirut/mc-mods#112).

### D-50 Os ofícios, feitos e medidos (C1 e C2)

(a) O D-49 fixou o desenho; esta entrada diz o que a construção mostrou. (b) e (c):
- **A povoação cresce por cima das obras.** Num teste, o acampamento que o construtor do clã ergue à volta de casa
  cobriu de terra batida o chão de uma quinta e de um celeiro construídos no chunk ao lado. No jogo seria igual quando
  a povoação sobe de nível (uma vila chega a 29 blocos do centro). Agora nenhuma obra fica a menos de 32 blocos do
  centro da povoação (mais o seu próprio raio), as obras da terra só a partir do segundo anel de chunks e as oficinas
  no terceiro.
- **Terceiro anel.** Com as oficinas no segundo e terceiro anéis, um cenário real (10 postos avançados, 5 noites) deu
  4338 recusas "perto da povoação" e 11 oficinas de pé; só no terceiro, 1806 recusas e **29 oficinas de pé** (10
  celeiros, 6 curtumes, 5 forjas, 8 torres), mais 5 quintas e 6 pastos, todas iguais depois de parar e arrancar.
- **Equipamento.** No mesmo cenário, clãs com 10 a 14 capangas em armadura de couro em 12 a 15, e outros com 4 armados.
  Ninguém chegou à malha e ferro em 5 noites: precisa de curtume e forja no mesmo clã. **p95 do mod 1,24 ms**, a parte
  das obras 0,86 ms; 28 trabalhadores e guardas à vista.
- **Laboratório.** Com ofícios: 42 clãs, 7,8 capangas, nível 1,40 (sem obras: 35, 5,8 e 1,58), 1,8 oficinas de pé e 2
  capangas armados por clã. O nível desce um pouco porque madeira e pedra vão para as oficinas; fica dentro da margem
  (0,8 a 1,4 vezes).
- **Pormenores do jogo.** A lanterna do celeiro pendura-se do telhado (pousada sobre ar, caía e a obra contava como
  estragada); o vigia sobe à torre de uma vez, ao chegar ao pé da escada (os mobs não sobem escadas pelos caminhos).
(d) Por fazer: o critério de trabalho do cenário (AC-45) só conta colheitas, árvores e pesca, que não houve nesta volta
(culturas ainda verdes, nenhuma serração nem pescaria de pé); as entregas (20) e os animais (27) mostram trabalho. Um
tick dos trabalhadores chegou a 17,7 ms uma vez, fora da janela medida; fica para ver.

## Comércio (TRADE.md)

### D-51 Caravanas, preços pela falta, e depois rotas e estradas

(a) O comércio era uma troca instantânea e invisível de 3 por 3 (D-8). Com oito recursos repartidos pela terra, obras e
ofícios, o utilizador quer explorá-lo a sério. (b) Escolhas do utilizador: seguir a recomendação, **caravanas e preços
primeiro**, depois **rotas, estradas e portagens**, depois **o jogador como comerciante** (que espera a resposta do
dono às Vendetas, pirut/mc-mods#112); caravanas de **mulas carregadas com escolta** (matar a escolta deixa as mulas e a
carga); preços em **troca direta com taxa**, sem moeda; estradas com **blocos reais** só em chão natural. O desenho e os
critérios (AC-56 a AC-60) estão no TRADE.md. (c) O estratega continua a decidir quem troca o quê com quem; as condições
(a taxa) acertam-se no motor, ao executar, entre o que cada lado aceitaria, mais perto do lado mais ganancioso: o
contrato do estratega não muda e os testes de equivalência continuam a valer. A caravana é estado do motor, como a
frente dos mineiros: anda fora de vista ao passo de quem caminha, e o jogo só a mostra (e a move) quando há quem veja.
Fecha o A15 (intercetar caravanas). (d) Rejeitado: moeda (esmeraldas), por ser um recurso novo sem uso próprio e mais
uma reafinação; caravanas que só existem à vista (um clã que ninguém vê teria comércio instantâneo, outro não).

### D-52 Caravanas e preços, feitos e medidos (R1)

(a) O D-51 fixou o desenho; esta entrada diz o que a construção mostrou. (b) e (c):
- **Preços colados ao máximo.** Com um clã cheio de madeira e outro sem nenhuma, o intervalo entre o que cada lado
  aceita é enorme (de 0,03 a 70 por 1), e o meio desse intervalo batia sempre no limite de 5 por 1: num servidor real,
  todas as trocas saíram a 5 por 1, nos dois sentidos. Agora o acordo é a média geométrica dos dois extremos (inclinada
  para o mais ganancioso): no mesmo cenário saíram 1,55, 0,84 e 0,44.
- **Mulas sem baú e mulas sufocadas.** Pôr o baú numa mula não lhe muda o inventário (o jogo fá-lo noutro método, que
  não é público); a mula passa a ser criada com o baú já nos dados, como o jogo a carrega. E a caravana aparecia no
  centro do acampamento do comprador, que o construtor ia erguendo por cima: as mulas vão para um sítio seguro perto do
  ponto da rota.
- **Ritmo.** À vista, a escolta andava a uns 0,6 blocos por segundo (parava em cada ponto da rota); agora segue logo
  para o seguinte e anda mais depressa, e fora de vista a caravana anda a 90 blocos por minuto.
- **Cenário `trade`** (servidor real, 5 acampamentos a 260 a 450 blocos uns dos outros, metade com madeira e metade com
  minério, 4 noites com 3 minutos de dia): 4 caravanas, todas vistas na estrada com mulas e escolta, uma de volta a casa
  com a troca feita, as outras a caminho e iguais depois de parar e arrancar. **p95 do mod 0,88 ms**; o pior tick das
  caravanas, 9,6 ms, é o de uma caravana a entrar no mundo (três capangas e duas mulas de uma vez).
- **Laboratório:** 41 clãs, 8,1 capangas, nível 1,40, 88 trocas. Os capangas ficam no limite da margem (1,4 vezes os
  5,8 sem obras): as caravanas atrasam as trocas, e um clã que espera pela madeira gasta menos e cria mais capangas.
(d) Por fazer: rotas, estradas e portagens (R2); o jogador como comerciante (R3, depois da resposta do dono às Vendetas).
(e) **Correção do teste (depois).** O GameTest `caravansWalkAndCanBeRobbed` falhava cerca de 1 vez em 3: o jogador
do teste tirava até 4 itens da mula, mas a carga é a que o preço manda e pode ser de só 2 ou 3 troncos (3 de minério a
uma taxa de pelo menos 0,2, em `Feud.terms`), e então a mula ficava vazia e a última verificação ("a mula fica com a
carga") falhava. O jogo estava certo; o teste passa a tirar metade do que a mula leva, e falha com uma mensagem clara se
ela levar menos de 2.

## Ambiguidades do blueprint

| ID | Estado | Resolução |
| --- | --- | --- |
| A1 | Resolvido | Os níveis mantêm-se; os limiares atuais são mínimos, e subir exige ainda pedra, minério e excedente de comida (D-7) |
| A2 | Resolvido | Chave `strategy` em `bloodfeud.properties`, ligada por omissão (D-11) |
| A3 | Resolvido | `CATCH_UP_NIGHTS` = 5 continua a valer para as noites estratégicas (AC-15) |
| A4 | Substituído | Território por raio de 192 blocos (F8) em vez de regiões de 64 × 64 (D-5); a substituir por células de um chunk que crescem pelo terreno (D-44, TERRITORY.md) |
| A5 | Resolvido | Divergência = pares de packs em estados diferentes entre execuções (D-6) |
| A6 | Resolvido | Lido `Live`, `FeudData`, `Screens`, `Ledger`, `FeudCommand`; a camada liga-se por `Live.configure` e `runNight` |
| A7 | Em aberto | O README raiz diz LGPL-3.0-only salvo indicação; a pasta do mod não tem licença própria. Não é aconselhamento jurídico |
| A8 | Resolvido | Pull request feito pelo utilizador |
| A9 | Resolvido | O conhecimento cresce com o contacto (`Tie.lastNight`); estranhos são vistos com mais erro |
| A10 | Resolvido | Local por omissão, thread própria com `strategyAsync`; remoto não feito (D-14) |
| A11 | Em aberto | Painel web fora de âmbito |
| A12 | Resolvido | O custo de guerra (`raidCost`) mantém-se |
| A13 | Resolvido | Economia abstrata substituída por recursos tipados (D-5) |
| A14 | Resolvido | Amostragem do ruído de biomas, sem ler blocos (D-5) |
| A15 | Resolvido | Roubar minério: matar um mineiro deixa cair a carga (D-38). Intercetar caravanas: as trocas viajam em caravanas de mulas com escolta que se podem roubar ou desfazer (D-51, D-52) |
| A16 | Resolvido | A hipótese "o softmax e o ruído causam a divergência" foi falsificada; a nova formulação foi aceite (D-6) |
| A17 | Resolvido | O Clojure (EPL-1.0) foi trocado pelo Kawa (MIT), compatível com LGPL/GPL (D-35) |
| A18 | Para depois | Ver ao vivo os packs e os seus líderes a fazer incursões (hoje só se sabe delas pelas notícias): o utilizador viu a de um rival sem ver os mobs. Fica para depois das Vendetas e da sala de guerra, que lhe dão a forma |
