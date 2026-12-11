# Labels de triagem

As skills falam em cinco papéis canônicos de triagem. Este arquivo mapeia cada papel para a label usada no GitHub Issues do Scout.

| Papel em mattpocock/skills | Label no Scout      | Significado                                    |
| -------------------------- | ------------------- | ---------------------------------------------- |
| `needs-triage`             | `needs-triage`      | O mantenedor precisa avaliar a issue           |
| `needs-info`               | `needs-info`        | Aguardando mais informação de quem abriu       |
| `ready-for-agent`          | `ready-for-agent`   | Totalmente especificada, pronta para um agente |
| `ready-for-human`          | `ready-for-human`   | Precisa de implementação humana                |
| `wontfix`                  | `wontfix`           | Não será feita                                 |

Os papéis de categoria usam as labels que o GitHub já cria: `bug` e `enhancement`.

Quando uma skill citar um papel (por exemplo, "aplique a label de pronta para agente"), use a label correspondente desta tabela.

A label `checagem` não é de triagem. O `revisor` a põe numa issue `checagem: <classe>` para cada classe de achado de código que um tipo, uma regra de lint, um teste de arquitetura ou o `repo-invariants` pegaria. Cada nova ocorrência vira um comentário. Com duas ocorrências ou mais, o sloth a reporta, e ela vira spec e ticket como qualquer outro trabalho.
